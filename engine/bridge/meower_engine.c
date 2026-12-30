/*
 * Small bridge between the app and baresip. libre is single threaded, so every
 * request is posted to the engine thread through a message queue and every
 * state change below happens on that thread.
 */
#include <errno.h>
#include <pthread.h>
#include <signal.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifdef __APPLE__
#include <TargetConditionals.h>
#endif

#include <re.h>
#include <baresip.h>

#include "meower_engine.h"

enum {
	STOP_TIMEOUT_MS = 2500,
	LEFTOVER_MS = 5000,
	DTMF_MS = 160,
};

#ifdef __ANDROID__
/* Registration is renewed early: a sleeping phone may be woken up late. */
#define REGISTER_PARAMS "regint=600;rwait=40"
#define SYSTEM_AUDIO "aaudio,"
/* The aaudio module only knows one channel. */
#define SYSTEM_CONFIG "ausrc_channels\t1\nauplay_channels\t1\n"
#else
#define REGISTER_PARAMS "regint=300"
#define SYSTEM_CONFIG ""
#if defined(_WIN32)
#define SYSTEM_AUDIO "wasapi,default"
#elif defined(__linux__)
#define SYSTEM_AUDIO "pulse,"
#elif defined(__APPLE__) && !TARGET_OS_IPHONE
#define SYSTEM_AUDIO "coreaudio,"
#else
#define SYSTEM_AUDIO "audiounit,"
#endif
#endif

enum command_type {
	CMD_DIAL,
	CMD_ANSWER,
	CMD_HANGUP,
	CMD_HOLD,
	CMD_MUTE,
	CMD_DTMF,
	CMD_TRANSFER,
	CMD_AUDIO_RESTART,
	CMD_SET_AUDIO,
	CMD_RECONNECT,
	CMD_WATCH,
	CMD_CONSULT,
	CMD_COMPLETE,
	CMD_WAKE,
	CMD_STOP,
};

struct command {
	int call;
	int value;
	char number[128];
	char list[MEOWER_MAX_WATCHED * 24];
};

/* One extension whose state the server reports to us. */
struct watch {
	struct le le;
	struct sipsub *sub;
	char number[24];
	bool wanted;
};

struct account_settings {
	char server[256];
	uint16_t port;
	char user[128];
	char auth_user[128];
	char password[256];
	char transport[8];
	enum meower_srtp srtp;
	bool verify_tls;
	char ca_file[1024];
	char audio_source[1100];
	char audio_player[1100];
};

/* Used by the caller of start/stop. */
static pthread_t thread;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t started = PTHREAD_COND_INITIALIZER;
static bool running;    /* guarded by lock */
static int start_error; /* guarded by lock */
static bool start_done; /* guarded by lock */
static struct mqueue *queue; /* guarded by lock */
static atomic_int next_call = 1;

/* Owned by the engine thread. */
static struct account_settings settings;
static meower_event_handler handler;
static void *handler_context;
static struct ua *ua;
static struct call *current;
static int current_id;
static bool current_secure;
/* The second call, to a colleague, while "current" waits on hold. */
static struct call *consult;
static int consult_id;
static bool consult_secure;
static bool completing; /* a transfer has been asked for */
static bool ending;     /* both calls are being hung up on purpose */
static struct tmr leftover_timer;
static int leftover_id;
static bool stopping;
static char pending_digit;
static int digit_call;
static struct tmr stop_timer;
static struct tmr dtmf_timer;
static struct list watches;
static bool registered;

/* SIP writes a quote inside a display name as \" and a backslash as \\. */
static void copy_display_name(char *out, size_t size, const char *name)
{
	size_t n = 0;

	for (const char *p = name ? name : ""; *p && n + 1 < size; p++) {
		if (*p == '\\' && p[1])
			p++;
		out[n++] = *p;
	}
	out[n] = '\0';
}

static void emit(enum meower_event_type type, int call, int scode,
		 const char *text)
{
	meower_event ev = {
		.type = type,
		.call = call,
		.scode = scode,
		.secure = current_secure,
		.text = text ? text : "",
		.peer_user = "",
		.peer_name = "",
	};

	if (handler)
		handler(&ev, handler_context);
}

static void log_line(uint32_t level, const char *msg)
{
	(void)level;
	emit(MEOWER_EV_LOG, 0, 0, msg);
}

static struct log log_hook = {.h = log_line};

/* "#" has to be written as %23 inside a SIP address. */
static bool build_uri(char *out, size_t size, const char *number)
{
	char user[3 * 128];
	size_t n = 0;
	bool brackets = strchr(settings.server, ':') != NULL;

	for (const char *p = number; *p; p++) {
		if (n + 4 >= sizeof(user))
			return false;
		if (*p == '#') {
			memcpy(user + n, "%23", 3);
			n += 3;
		}
		else if (strchr("0123456789*+-._", *p) ||
			 (*p >= 'a' && *p <= 'z') || (*p >= 'A' && *p <= 'Z')) {
			user[n++] = *p;
		}
		else {
			return false;
		}
	}
	user[n] = '\0';
	if (!n)
		return false;

	if (settings.port)
		n = re_snprintf(out, size, "sip:%s@%s%s%s:%u", user,
				brackets ? "[" : "", settings.server,
				brackets ? "]" : "", settings.port);
	else
		n = re_snprintf(out, size, "sip:%s@%s%s%s", user,
				brackets ? "[" : "", settings.server,
				brackets ? "]" : "");

	return (int)n > 0;
}

static void copy_peer(char *user, size_t user_size, const char *uri)
{
	struct sip_addr addr;
	struct pl pl;
	size_t n = 0;

	user[0] = '\0';
	if (!uri)
		return;

	pl_set_str(&pl, uri);
	if (sip_addr_decode(&addr, &pl))
		return;

	for (size_t i = 0; i < addr.uri.user.l && n + 1 < user_size; i++) {
		if (i + 2 < addr.uri.user.l && addr.uri.user.p[i] == '%' &&
		    !memcmp(addr.uri.user.p + i, "%23", 3)) {
			user[n++] = '#';
			i += 2;
		}
		else {
			user[n++] = addr.uri.user.p[i];
		}
	}
	user[n] = '\0';
}

static void report_line(const char *number, enum meower_line line)
{
	meower_event out = {.type = MEOWER_EV_LINE, .count = line, .text = "",
			    .peer_user = number, .peer_name = ""};

	if (handler)
		handler(&out, handler_context);
}

static bool body_has(const struct sip_msg *msg, const char *text)
{
	struct pl body;

	pl_set_mbuf(&body, msg->mb);
	return pl_strstr(&body, text) != NULL;
}

/* Asterisk describes a line in PIDF, with a fixed English note. */
static enum meower_line line_of(const struct sip_msg *msg)
{
	if (body_has(msg, "Ringing"))
		return MEOWER_LINE_RINGING;
	if (body_has(msg, "On the phone") || body_has(msg, "On hold") ||
	    body_has(msg, "Busy"))
		return MEOWER_LINE_BUSY;
	if (body_has(msg, "<basic>closed</basic>"))
		return MEOWER_LINE_OFFLINE;
	if (body_has(msg, "<basic>open</basic>"))
		return MEOWER_LINE_FREE;
	return MEOWER_LINE_UNKNOWN;
}

static int watch_auth(char **username, char **password, const char *realm,
		      void *arg)
{
	(void)arg;
	return ua ? account_auth(ua_account(ua), username, password, realm)
		  : ENOENT;
}

static void watch_notify(struct sip *sip, const struct sip_msg *msg,
			 void *arg)
{
	struct watch *watch = arg;

	if (mbuf_get_left(msg->mb))
		report_line(watch->number, line_of(msg));

	(void)sip_treply(NULL, sip, msg, 200, "OK");
}

static void watch_closed(int err, const struct sip_msg *msg,
			 const struct sipevent_substate *substate, void *arg)
{
	struct watch *watch = arg;
	(void)substate;

	info("meower: no news about %s: %u %m\n", watch->number,
	     msg ? msg->scode : 0, err);
	/* Kept without a subscription, so it is not asked for again and again. */
	watch->sub = mem_deref(watch->sub);
	report_line(watch->number, MEOWER_LINE_UNKNOWN);
}

static void watch_destructor(void *arg)
{
	struct watch *watch = arg;

	list_unlink(&watch->le);
	mem_deref(watch->sub);
}

static bool build_uri(char *out, size_t size, const char *number);

static void watch_start(struct watch *watch)
{
	struct account *acc = ua_account(ua);
	const char *routev[1];
	char uri[512];
	int err;

	if (!build_uri(uri, sizeof(uri), watch->number))
		return;

	routev[0] = ua_outbound(ua);

	err = sipevent_subscribe(&watch->sub, uag_sipevent_sock(), uri, NULL,
				 account_aor(acc), "presence", NULL, 600,
				 ua_cuser(ua), routev, routev[0] ? 1 : 0,
				 watch_auth, NULL, false, NULL, watch_notify,
				 watch_closed, watch,
				 "Accept: application/pidf+xml\r\n");
	if (err)
		warning("meower: cannot watch %s: %m\n", watch->number, err);
}

static struct watch *watch_find(const char *number)
{
	for (struct le *le = watches.head; le; le = le->next) {
		struct watch *watch = le->data;

		if (!strcmp(watch->number, number))
			return watch;
	}

	return NULL;
}

/* Keeps what is already followed, adds what is new and drops the rest. */
static void watch_list(char *numbers)
{
	struct le *le;
	char *save = NULL;
	int count = 0;

	for (le = watches.head; le; le = le->next)
		((struct watch *)le->data)->wanted = false;

	for (char *number = strtok_r(numbers, " ", &save);
	     number && count < MEOWER_MAX_WATCHED;
	     number = strtok_r(NULL, " ", &save)) {
		struct watch *watch = watch_find(number);

		if (!watch) {
			if (strlen(number) >= sizeof(watch->number))
				continue;
			watch = mem_zalloc(sizeof(*watch), watch_destructor);
			if (!watch)
				break;
			str_ncpy(watch->number, number, sizeof(watch->number));
			list_append(&watches, &watch->le, watch);
			if (registered && ua)
				watch_start(watch);
		}
		if (!watch->wanted)
			++count;
		watch->wanted = true;
	}

	le = watches.head;
	while (le) {
		struct watch *watch = le->data;

		le = le->next;
		if (!watch->wanted)
			mem_deref(watch);
	}
}

static void watch_pending(void)
{
	for (struct le *le = watches.head; le; le = le->next) {
		struct watch *watch = le->data;

		if (!watch->sub)
			watch_start(watch);
	}
}

static void forget_call(void)
{
	current = NULL;
	current_id = 0;
	current_secure = false;
	completing = false;
	pending_digit = 0;
	tmr_cancel(&dtmf_timer);
}

static void forget_consult(void)
{
	consult = NULL;
	consult_id = 0;
	consult_secure = false;
}

/* 0 for a call that is neither of the two. */
static int id_of(const struct call *call)
{
	if (call && call == current)
		return current_id;
	if (call && call == consult)
		return consult_id;
	return 0;
}

static struct call *call_of(int id)
{
	if (current && id == current_id)
		return current;
	if (consult && id == consult_id)
		return consult;
	return NULL;
}

/* A held call must neither use the microphone nor be heard. */
static void set_aside(struct call *call)
{
	call_set_media_direction(call, SDP_INACTIVE, SDP_INACTIVE);
	(void)call_hold(call, true);
	audio_stop(call_audio(call));
}

static void take_back(struct call *call)
{
	call_set_media_direction(call, SDP_SENDRECV, SDP_INACTIVE);
	(void)call_hold(call, false);
}

/* After a transfer the server ends the second call; this is in case it does not. */
static void drop_leftover(void *arg)
{
	(void)arg;
	if (current && current_id == leftover_id)
		ua_hangup(ua, current, 0, NULL);
}

/* The call that was waiting has gone, so the second one is now the only one. */
static void promote_consult(void)
{
	current = consult;
	current_id = consult_id;
	current_secure = consult_secure;
	forget_consult();
}

static void end_both(void)
{
	ending = true;
	if (consult)
		ua_hangup(ua, consult, 0, NULL);
	if (current)
		ua_hangup(ua, current,
			  call_state(current) == CALL_STATE_INCOMING ? 486 : 0,
			  NULL);
	ending = false;
}

static void on_event(enum bevent_ev ev, struct bevent *event, void *arg)
{
	struct call *call = bevent_get_call(event);
	const char *text = bevent_get_text(event);
	(void)arg;

	switch (ev) {

	case BEVENT_REGISTERING:
		emit(MEOWER_EV_REGISTERING, 0, 0, NULL);
		break;

	case BEVENT_REGISTER_OK:
	case BEVENT_FALLBACK_OK:
		emit(MEOWER_EV_REGISTERED, 0, 0, text);
		if (!registered) {
			registered = true;
			watch_pending();
		}
		break;

	case BEVENT_REGISTER_FAIL:
		registered = false;
		emit(MEOWER_EV_REGISTER_FAILED, 0,
		     text ? (int)strtol(text, NULL, 10) : 0, text);
		break;

	case BEVENT_CALL_INCOMING: {
		char user[128];
		char name[256];
		meower_event out = {.type = MEOWER_EV_INCOMING, .text = ""};

		if (current && current != call) {
			ua_hangup(bevent_get_ua(event), call, 486, "Busy Here");
			break;
		}
		current = call;
		current_id = atomic_fetch_add(&next_call, 1);
		copy_peer(user, sizeof(user), call_peeruri(call));
		out.call = current_id;
		out.peer_user = user;
		copy_display_name(name, sizeof(name), call_peername(call));
		out.peer_name = name;
		if (handler)
			handler(&out, handler_context);
		break;
	}

	case BEVENT_CALL_RINGING:
		if (id_of(call))
			emit(MEOWER_EV_RINGING, id_of(call), 0, NULL);
		break;

	case BEVENT_CALL_PROGRESS:
		if (id_of(call))
			emit(MEOWER_EV_EARLY_MEDIA, id_of(call), 0, NULL);
		break;

	case BEVENT_CALL_ESTABLISHED:
		if (id_of(call))
			emit(MEOWER_EV_CONNECTED, id_of(call), 0, NULL);
		break;

	case BEVENT_CALL_RTPESTAB:
		if (id_of(call))
			emit(MEOWER_EV_AUDIO_FLOWING, id_of(call), 0, NULL);
		break;

	case BEVENT_CALL_MENC:
		/* "<event>,<stream>,..." where event 0 means secure */
		if (id_of(call) && text && text[0] == '0') {
			if (call == current)
				current_secure = true;
			else
				consult_secure = true;
			emit(MEOWER_EV_SECURE, id_of(call), 0, text);
		}
		break;

	case BEVENT_CALL_TRANSFER_FAILED:
		if (call == current) {
			completing = false;
			emit(MEOWER_EV_TRANSFER_FAILED, current_id,
			     text ? (int)strtol(text, NULL, 10) : 0, text);
		}
		break;

	case BEVENT_CALL_CLOSED:
		if (call && call == consult) {
			int id = consult_id;

			emit(MEOWER_EV_CLOSED, id, call_scode(call), text);
			forget_consult();
			if (current && !completing && !ending)
				take_back(current);
		}
		else if (call && call == current) {
			int id = current_id;
			int scode = call_scode(call);
			bool transferred = completing;

			emit(MEOWER_EV_CLOSED, id, scode, text);
			forget_call();
			if (consult) {
				promote_consult();
				if (transferred) {
					leftover_id = current_id;
					tmr_start(&leftover_timer, LEFTOVER_MS,
						  drop_leftover, NULL);
				}
			}
		}
		break;

	case BEVENT_AUDIO_ERROR:
		emit(MEOWER_EV_AUDIO_ERROR, current_id, 0, text);
		break;

	case BEVENT_MWI_NOTIFY: {
		/* "...Voice-Message: <new>/<old> ..." */
		const char *line = text ? strstr(text, "Voice-Message:") : NULL;
		meower_event out = {.type = MEOWER_EV_VOICEMAIL, .text = "",
				    .peer_user = "", .peer_name = ""};

		if (line)
			out.count = (int)strtol(line + 14, NULL, 10);
		else if (!text || !strstr(text, "Messages-Waiting:"))
			break;
		else if (strstr(text, "Messages-Waiting: yes"))
			out.count = 1;
		if (handler)
			handler(&out, handler_context);
		break;
	}

	default:
		break;
	}
}

static void send_release(void *arg)
{
	(void)arg;
	if (call_of(digit_call) && pending_digit)
		(void)call_send_digit(call_of(digit_call), KEYCODE_REL);
	pending_digit = 0;
}

static void finish(void *arg)
{
	(void)arg;
	re_cancel();
}

/* Splits "module,device". Device names may contain anything, even spaces. */
static void split_audio(const char *text, char *module, size_t module_size,
			char *device, size_t device_size)
{
	const char *comma = strchr(text, ',');

	str_ncpy(module, text, module_size);
	str_ncpy(device, comma ? comma + 1 : "", device_size);
	module[strcspn(module, ",")] = '\0';
}

/* What new calls use. Not through the text above: that ends at a space. */
static void apply_audio(void)
{
	struct config_audio *audio = &conf_config()->audio;

	split_audio(settings.audio_source, audio->src_mod,
		    sizeof(audio->src_mod), audio->src_dev,
		    sizeof(audio->src_dev));
	split_audio(settings.audio_player, audio->play_mod,
		    sizeof(audio->play_mod), audio->play_dev,
		    sizeof(audio->play_dev));
	str_ncpy(audio->alert_mod, audio->play_mod, sizeof(audio->alert_mod));
	str_ncpy(audio->alert_dev, audio->play_dev, sizeof(audio->alert_dev));
}

static void restart_audio(void)
{
	struct call *active = consult ? consult : current;
	struct audio *au = active ? call_audio(active) : NULL;
	const struct config_audio *audio = &conf_config()->audio;

	if (!au)
		return;

	if (audio_codec(au, true))
		(void)audio_set_source(au, audio->src_mod, audio->src_dev);
	if (audio_codec(au, false))
		(void)audio_set_player(au, audio->play_mod, audio->play_dev);
}

static void on_command(int type, void *data, void *arg)
{
	struct command *cmd = data;
	bool mine = cmd && current && cmd->call == current_id;
	struct call *target = cmd ? call_of(cmd->call) : NULL;
	char uri[512];
	(void)arg;

	switch (type) {

	case CMD_DIAL: {
		struct call *call = NULL;
		int err = EINVAL;

		if (current)
			err = EBUSY;
		else if (build_uri(uri, sizeof(uri), cmd->number))
			err = ua_connect(ua, &call, NULL, uri, VIDMODE_OFF);

		if (err) {
			emit(MEOWER_EV_CLOSED, cmd->call, 0, strerror(err));
			break;
		}
		current = call;
		current_id = cmd->call;
		break;
	}

	case CMD_ANSWER:
		if (mine) {
			int err = ua_answer(ua, current, VIDMODE_OFF);

			if (err)
				ua_hangup(ua, current, 500, "Answer failed");
		}
		break;

	case CMD_HANGUP:
		/* Ending the main call ends everything; ending the second one
		 * goes back to the first. */
		if (mine)
			end_both();
		else if (target)
			ua_hangup(ua, target, 0, NULL);
		break;

	case CMD_HOLD:
		if (target && !(mine && consult))
			(void)call_hold(target, cmd->value != 0);
		break;

	case CMD_MUTE:
		if (target)
			audio_mute(call_audio(target), cmd->value != 0);
		break;

	case CMD_DTMF:
		if (target) {
			send_release(NULL);
			if (!call_send_digit(target, (char)cmd->value)) {
				pending_digit = (char)cmd->value;
				digit_call = cmd->call;
				tmr_start(&dtmf_timer, DTMF_MS, send_release,
					  NULL);
			}
		}
		break;

	case CMD_CONSULT: {
		struct call *call = NULL;
		int err = EINVAL;

		if (mine && !consult && !completing &&
		    call_state(current) == CALL_STATE_ESTABLISHED &&
		    build_uri(uri, sizeof(uri), cmd->number)) {
			set_aside(current);
			err = ua_connect(ua, &call, NULL, uri, VIDMODE_OFF);
			if (err)
				take_back(current);
		}

		if (err) {
			emit(MEOWER_EV_CLOSED, cmd->value, 0, strerror(err));
			break;
		}
		consult = call;
		consult_id = cmd->value;
		break;
	}

	case CMD_COMPLETE:
		if (mine) {
			int err = EINVAL;

			if (consult &&
			    call_state(consult) == CALL_STATE_ESTABLISHED) {
				completing = true;
				err = call_replace_transfer(current, consult);
			}
			if (err) {
				completing = false;
				emit(MEOWER_EV_TRANSFER_FAILED, current_id, 0,
				     strerror(err));
			}
		}
		break;

	case CMD_TRANSFER:
		if (mine) {
			int err = EINVAL;

			if (build_uri(uri, sizeof(uri), cmd->number))
				err = call_transfer(current, uri);
			if (err)
				emit(MEOWER_EV_TRANSFER_FAILED, current_id, 0,
				     strerror(err));
		}
		break;

	case CMD_AUDIO_RESTART:
		restart_audio();
		break;

	case CMD_SET_AUDIO: {
		char *player = strchr(cmd->list, '\n');

		*player++ = '\0';
		str_ncpy(settings.audio_source, cmd->list,
			 sizeof(settings.audio_source));
		str_ncpy(settings.audio_player, player,
			 sizeof(settings.audio_player));
		apply_audio();
		restart_audio();
		break;
	}

	case CMD_RECONNECT:
		(void)uag_reset_transp(true, current != NULL);
		break;

	case CMD_WAKE:
		/* The main loop looks at its timers after every command. */
		break;

	case CMD_WATCH:
		if (!stopping)
			watch_list(cmd->list);
		break;

	case CMD_STOP:
		if (stopping)
			break;
		stopping = true;
		/* Unsubscribes while there is still a connection to do it on. */
		list_flush(&watches);
		/* Unregistering needs a reply; do not wait forever for it. */
		tmr_start(&stop_timer, STOP_TIMEOUT_MS, finish, NULL);
		end_both();
		ua = NULL;
		ua_stop_all(false);
		break;
	}

	free(cmd);
}

static void on_exit_ready(void *arg)
{
	(void)arg;
	re_cancel();
}

static int load_module_of(const char *driver)
{
	char name[64];
	char *comma;

	str_ncpy(name, driver, sizeof(name));
	comma = strchr(name, ',');
	if (comma)
		*comma = '\0';
	return module_load(".", name);
}

static int setup_account(void)
{
	char aor[1024];
	char port[8] = "";
	const bool brackets = strchr(settings.server, ':') != NULL;
	const char *menc = settings.srtp == MEOWER_SRTP_REQUIRED
				   ? ";mediaenc=srtp-mand"
			   : settings.srtp == MEOWER_SRTP_OPTIONAL
				   ? ";mediaenc=srtp"
				   : "";
	int err;

	if (settings.port)
		(void)re_snprintf(port, sizeof(port), ":%u", settings.port);

	if (re_snprintf(aor, sizeof(aor),
			"<sip:%s@%s%s%s%s;transport=%s>;auth_user=%s"
			/* Send everything this way; without it some requests
			 * (voicemail counts) would leave over clear UDP. */
			";outbound=\"sip:%s%s%s%s;transport=%s\""
			";" REGISTER_PARAMS ";answermode=manual;mwi=yes%s"
			";audio_codecs=opus/48000/2,G722/16000/1,"
			"PCMA/8000/1,PCMU/8000/1",
			settings.user, brackets ? "[" : "", settings.server,
			brackets ? "]" : "", port, settings.transport,
			settings.auth_user, brackets ? "[" : "",
			settings.server, brackets ? "]" : "", port,
			settings.transport, menc) < 0)
		return EINVAL;

	err = ua_alloc(&ua, aor);
	if (err)
		return err;

	/* Set separately: a password may contain ";" or quotes. */
	err = account_set_auth_pass(ua_account(ua), settings.password);
	if (err)
		return err;

	return ua_register(ua);
}

static int setup(void)
{
	static const char *const modules[] = {
		"g711", "libg722", "opus", "auconv", "auresamp", "srtp",
		"mwi",
#ifndef __ANDROID__
		"netroam", /* Android reports network changes to the app */
#endif
	};
	char conf[4096];
	int n;
	int err;

	n = re_snprintf(conf, sizeof(conf),
			"dns_getaddrinfo\tyes\n"
			SYSTEM_CONFIG
			"call_max_calls\t2\n" /* one more, for asking first */
			"call_accept\tyes\n" /* ring on incoming calls */
			"sip_verify_server\t%s\n",
			settings.verify_tls ? "yes" : "no");
	if (n < 0)
		return EINVAL;

	err = conf_configure_buf((const uint8_t *)conf, (size_t)n);
	if (err)
		return err;

	/* Set directly: in the text above, a value ends at the first space. */
	if (settings.ca_file[0]) {
		str_ncpy(conf_config()->sip.cafile, settings.ca_file,
			 sizeof(conf_config()->sip.cafile));
		conf_config()->sip.capath[0] = '\0';
	}
	apply_audio();

	err = baresip_init(conf_config());
	if (err)
		return err;

	for (size_t i = 0; i < RE_ARRAY_SIZE(modules); i++) {
		err = module_load(".", modules[i]);
		if (err)
			return err;
	}
	err = load_module_of(settings.audio_source);
	if (!err && strncmp(settings.audio_source, settings.audio_player,
			    strcspn(settings.audio_source, ",") + 1))
		err = load_module_of(settings.audio_player);
	if (err)
		return err;

	err = ua_init("Meower SIP", true, true, true);
	if (err)
		return err;

	uag_set_exit_handler(on_exit_ready, NULL);
	err = bevent_register(on_event, NULL);
	if (err)
		return err;

	return setup_account();
}

static void teardown(void)
{
	tmr_cancel(&stop_timer);
	tmr_cancel(&dtmf_timer);
	tmr_cancel(&leftover_timer);
	bevent_unregister(on_event);
	forget_call();
	forget_consult();
	list_flush(&watches);
	registered = false;
	ua = NULL;
	ua_stop_all(true);
	ua_close();
	module_app_unload();
	conf_close();
	baresip_close();
	mod_close();
}

static void *engine_main(void *arg)
{
	struct mqueue *mq = NULL;
	int err;
	(void)arg;

	err = libre_init();
	if (!err) {
		log_enable_stdout(false);
		log_register_handler(&log_hook);
		tmr_init(&stop_timer);
		tmr_init(&dtmf_timer);
		tmr_init(&leftover_timer);
		(void)re_thread_async_init(2);
		err = mqueue_alloc(&mq, on_command, NULL);
		if (!err)
			err = setup();
	}

	pthread_mutex_lock(&lock);
	queue = err ? NULL : mq;
	start_error = err;
	start_done = true;
	pthread_cond_signal(&started);
	pthread_mutex_unlock(&lock);

	if (!err)
		(void)re_main(NULL);

	pthread_mutex_lock(&lock);
	queue = NULL;
	pthread_mutex_unlock(&lock);

	mem_deref(mq);
	teardown();
	log_unregister_handler(&log_hook);
	re_thread_async_close();
	libre_close();

	return NULL;
}

/* Rejects anything that could change the meaning of the account line. */
static bool copy_field(char *out, size_t size, const char *in,
		       const char *forbidden)
{
	if (!in)
		in = "";
	if (strlen(in) >= size)
		return false;
	for (const char *p = in; *p; p++) {
		if ((unsigned char)*p < 0x20 ||
		    (forbidden && strchr(forbidden, *p)))
			return false;
	}
	strcpy(out, in);
	return true;
}

int meower_start(const meower_settings *in, meower_event_handler event_handler,
		 void *context)
{
	static const char *const unsafe = " <>;,@\"'?&=%";
	const char *source, *player;
	int err;

	if (!in || !event_handler || !in->server || !in->user ||
	    !in->transport)
		return EINVAL;

	pthread_mutex_lock(&lock);
	if (running) {
		pthread_mutex_unlock(&lock);
		return EALREADY;
	}

	memset(&settings, 0, sizeof(settings));
	source = in->audio_source ? in->audio_source : SYSTEM_AUDIO;
	player = in->audio_player ? in->audio_player : SYSTEM_AUDIO;

	if (!copy_field(settings.server, sizeof(settings.server), in->server,
			unsafe) ||
	    !copy_field(settings.user, sizeof(settings.user), in->user,
			" <>;:,@\"'?&=%") ||
	    !copy_field(settings.auth_user, sizeof(settings.auth_user),
			in->auth_user && in->auth_user[0] ? in->auth_user
							  : in->user,
			" <>;:,@\"'?&=%") ||
	    !copy_field(settings.password, sizeof(settings.password),
			in->password, NULL) ||
	    !copy_field(settings.ca_file, sizeof(settings.ca_file),
			in->ca_file, NULL) ||
	    !copy_field(settings.audio_source, sizeof(settings.audio_source),
			source, NULL) ||
	    !copy_field(settings.audio_player, sizeof(settings.audio_player),
			player, NULL) ||
	    !settings.server[0] || !settings.user[0] ||
	    (strcmp(in->transport, "tls") && strcmp(in->transport, "tcp") &&
	     strcmp(in->transport, "udp"))) {
		pthread_mutex_unlock(&lock);
		return EINVAL;
	}
	strcpy(settings.transport, in->transport);
	settings.port = in->port;
	settings.srtp = in->srtp;
	settings.verify_tls = in->verify_tls;

	handler = event_handler;
	handler_context = context;
	stopping = false;
	start_done = false;
#ifdef SIGPIPE
	(void)signal(SIGPIPE, SIG_IGN);
#endif

	err = pthread_create(&thread, NULL, engine_main, NULL);
	if (!err) {
		while (!start_done)
			pthread_cond_wait(&started, &lock);
		err = start_error;
		running = !err;
	}
	pthread_mutex_unlock(&lock);

	if (err && start_done)
		pthread_join(thread, NULL);

	return err;
}

static bool post(enum command_type type, int call, int value,
		 const char *number)
{
	struct command *cmd = calloc(1, sizeof(*cmd));
	bool sent = false;

	if (!cmd)
		return false;
	cmd->call = call;
	cmd->value = value;
	if (number)
		(void)snprintf(cmd->number, sizeof(cmd->number), "%s", number);

	pthread_mutex_lock(&lock);
	if (queue)
		sent = mqueue_push(queue, type, cmd) == 0;
	pthread_mutex_unlock(&lock);

	if (!sent)
		free(cmd);
	return sent;
}

void meower_stop(void)
{
	bool was_running;

	pthread_mutex_lock(&lock);
	was_running = running;
	pthread_mutex_unlock(&lock);
	if (!was_running)
		return;

	(void)post(CMD_STOP, 0, 0, NULL);
	pthread_join(thread, NULL);

	pthread_mutex_lock(&lock);
	running = false;
	handler = NULL;
	pthread_mutex_unlock(&lock);
}

int meower_dial(const char *number)
{
	int id;

	if (!number || !number[0] || strlen(number) >= 128)
		return -EINVAL;

	id = atomic_fetch_add(&next_call, 1);
	return post(CMD_DIAL, id, 0, number) ? id : -ENOTCONN;
}

void meower_answer(int call)
{
	(void)post(CMD_ANSWER, call, 0, NULL);
}

void meower_hangup(int call)
{
	(void)post(CMD_HANGUP, call, 0, NULL);
}

void meower_hold(int call, bool hold)
{
	(void)post(CMD_HOLD, call, hold, NULL);
}

void meower_mute(int call, bool mute)
{
	(void)post(CMD_MUTE, call, mute, NULL);
}

void meower_dtmf(int call, char key)
{
	(void)post(CMD_DTMF, call, key, NULL);
}

void meower_transfer(int call, const char *number)
{
	(void)post(CMD_TRANSFER, call, 0, number);
}

void meower_watch(const char *numbers)
{
	struct command *cmd = calloc(1, sizeof(*cmd));
	bool sent = false;

	if (!cmd)
		return;
	(void)snprintf(cmd->list, sizeof(cmd->list), "%s",
		       numbers ? numbers : "");

	pthread_mutex_lock(&lock);
	if (queue)
		sent = mqueue_push(queue, CMD_WATCH, cmd) == 0;
	pthread_mutex_unlock(&lock);

	if (!sent)
		free(cmd);
}

int meower_consult(int call, const char *number)
{
	int id;

	if (!number || !number[0] || strlen(number) >= 128)
		return -EINVAL;

	id = atomic_fetch_add(&next_call, 1);
	return post(CMD_CONSULT, call, id, number) ? id : -ENOTCONN;
}

void meower_complete_transfer(int call)
{
	(void)post(CMD_COMPLETE, call, 0, NULL);
}

void meower_audio_restart(void)
{
	(void)post(CMD_AUDIO_RESTART, 0, 0, NULL);
}

void meower_set_audio(const char *source, const char *player)
{
	struct command *cmd = calloc(1, sizeof(*cmd));
	bool sent = false;

	if (!cmd)
		return;
	(void)snprintf(cmd->list, sizeof(cmd->list), "%s\n%s",
		       source && source[0] ? source : SYSTEM_AUDIO,
		       player && player[0] ? player : SYSTEM_AUDIO);

	pthread_mutex_lock(&lock);
	if (queue)
		sent = mqueue_push(queue, CMD_SET_AUDIO, cmd) == 0;
	pthread_mutex_unlock(&lock);

	if (!sent)
		free(cmd);
}

void meower_reconnect(void)
{
	(void)post(CMD_RECONNECT, 0, 0, NULL);
}

void meower_wake(void)
{
	(void)post(CMD_WAKE, 0, 0, NULL);
}
