/*
 * Drives the engine bridge against a real Asterisk (see run.sh).
 *
 * usage: calltest <server> <extension> <port> <transport> <srtp 0|1|2>
 *                 <ca-file|-> <rx.wav> <asterisk.conf>
 */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "meower_engine.h"

struct record {
	enum meower_event_type type;
	int call, scode, count;
	bool secure;
	char text[160];
	char peer[64];
};

static struct record events[4096];
static int n_events, read_pos;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t arrived = PTHREAD_COND_INITIALIZER;
static const char *asterisk_conf;
static int verbose;

static void on_event(const meower_event *ev, void *context)
{
	(void)context;
	if (ev->type == MEOWER_EV_LOG) {
		if (verbose)
			fprintf(stderr, "  | %s", ev->text);
		return;
	}
	pthread_mutex_lock(&lock);
	if (n_events < 4096) {
		struct record *r = &events[n_events++];

		r->type = ev->type;
		r->call = ev->call;
		r->scode = ev->scode;
		r->count = ev->count;
		r->secure = ev->secure;
		snprintf(r->text, sizeof(r->text), "%s", ev->text);
		snprintf(r->peer, sizeof(r->peer), "%s", ev->peer_user);
	}
	pthread_cond_broadcast(&arrived);
	pthread_mutex_unlock(&lock);
}

/* Returns the first event of this type that has not been looked at yet. */
static const struct record *wait_for(enum meower_event_type type, int seconds)
{
	struct timespec until;
	const struct record *found = NULL;

	clock_gettime(CLOCK_REALTIME, &until);
	until.tv_sec += seconds;

	pthread_mutex_lock(&lock);
	for (;;) {
		while (read_pos < n_events && !found) {
			if (events[read_pos].type == type)
				found = &events[read_pos];
			read_pos++;
		}
		if (found ||
		    pthread_cond_timedwait(&arrived, &lock, &until))
			break;
	}
	pthread_mutex_unlock(&lock);
	return found;
}

/* True if any event of this type has arrived since position "from". */
static bool seen_since(int from, enum meower_event_type type)
{
	bool yes = false;

	pthread_mutex_lock(&lock);
	for (int i = from; i < n_events; i++)
		yes |= events[i].type == type;
	pthread_mutex_unlock(&lock);
	return yes;
}

static int mark(void)
{
	int pos;

	pthread_mutex_lock(&lock);
	pos = read_pos = n_events;
	pthread_mutex_unlock(&lock);
	return pos;
}

static void asterisk(const char *command)
{
	char line[1024];

	snprintf(line, sizeof(line), "asterisk -C '%s' -rx '%s' >/dev/null",
		 asterisk_conf, command);
	if (system(line))
		fprintf(stderr, "asterisk command failed: %s\n", command);
}

#define CHECK(expr, what)                                              \
	do {                                                           \
		if (!(expr)) {                                         \
			printf("FAIL: %s (line %d)\n", what, __LINE__); \
			meower_stop();                                 \
			exit(1);                                       \
		}                                                      \
		printf("ok: %s\n", what);                              \
		fflush(stdout);                                        \
	} while (0)

/* Loudest sample in a 16-bit PCM WAV file. */
static int loudness(const char *path)
{
	FILE *f = fopen(path, "rb");
	int peak = 0;
	short sample;

	if (!f)
		return -1;
	if (!fseek(f, 44, SEEK_SET)) {
		while (fread(&sample, sizeof(sample), 1, f) == 1) {
			int v = abs(sample);

			if (v > peak)
				peak = v;
		}
	}
	fclose(f);
	return peak;
}

int main(int argc, char *argv[])
{
	const struct record *ev;
	char player[1100], incoming[128];
	int call, from, err;

	if (argc != 9) {
		fprintf(stderr, "usage: see calltest.c\n");
		return 2;
	}
	verbose = getenv("CALLTEST_VERBOSE") != NULL;
	const char *server = argv[1];
	argv++;
	asterisk_conf = argv[7];
	snprintf(player, sizeof(player), "aufile,%s", argv[6]);
	snprintf(incoming, sizeof(incoming),
		 "channel originate PJSIP/%s application Echo", argv[1]);

	meower_settings s = {
		.server = server,
		.port = (uint16_t)atoi(argv[2]),
		.user = argv[1],
		.password = "wrong;pass\">word",
		.transport = argv[3],
		.srtp = (enum meower_srtp)atoi(argv[4]),
		.verify_tls = strcmp(argv[5], "-") != 0,
		.ca_file = strcmp(argv[5], "-") ? argv[5] : NULL,
		.audio_source = "ausine,440",
		.audio_player = player,
	};

	CHECK(!meower_start(&s, on_event, NULL), "engine starts");
	CHECK(wait_for(MEOWER_EV_REGISTER_FAILED, 15),
	      "wrong password is refused");
	meower_stop();

	s.password = "test;pass\">word";
	mark();
	CHECK(!meower_start(&s, on_event, NULL), "engine starts a second time");
	CHECK(wait_for(MEOWER_EV_REGISTERED, 15), "registers");
	ev = wait_for(MEOWER_EV_VOICEMAIL, 15);
	CHECK(ev && ev->count == 1, "voicemail count arrives");

	/* A call with audio in both directions. */
	remove(argv[6]);
	mark();
	call = meower_dial("600");
	CHECK(call > 0, "dial accepted");
	ev = wait_for(MEOWER_EV_CONNECTED, 15);
	CHECK(ev && ev->call == call, "echo call connects");
	sleep(3);
	CHECK(seen_since(0, MEOWER_EV_AUDIO_FLOWING), "audio packets arrive");
	/* Extension 111 encrypts, 110 does not; never claim more than that. */
	if (s.srtp != MEOWER_SRTP_OFF && !strcmp(argv[1], "111"))
		CHECK(seen_since(0, MEOWER_EV_SECURE), "audio is encrypted");
	else
		CHECK(!seen_since(0, MEOWER_EV_SECURE),
		      "audio is not reported as encrypted");
	meower_hold(call, true);
	sleep(1);
	meower_hold(call, false);
	sleep(1);
	meower_mute(call, true);
	meower_mute(call, false);
	from = mark();
	meower_hangup(call);
	ev = wait_for(MEOWER_EV_CLOSED, 10);
	CHECK(ev && ev->call == call, "hang up ends the call");
	CHECK(loudness(argv[6]) > 3000, "the echoed tone was received");

	mark();
	call = meower_dial("601");
	ev = wait_for(MEOWER_EV_CLOSED, 15);
	CHECK(ev && ev->call == call && ev->scode == 486, "busy is reported");

	mark();
	call = meower_dial("999");
	ev = wait_for(MEOWER_EV_CLOSED, 15);
	CHECK(ev && ev->call == call && ev->scode == 404,
	      "unknown number is reported");

	mark();
	call = meower_dial("602");
	CHECK(wait_for(MEOWER_EV_RINGING, 15), "ringing is reported");
	meower_hangup(call);
	ev = wait_for(MEOWER_EV_CLOSED, 10);
	CHECK(ev && ev->call == call, "cancel while ringing");

	/* Keypad tones: 603 hangs up with "user busy" after the right code. */
	mark();
	call = meower_dial("603");
	CHECK(wait_for(MEOWER_EV_CONNECTED, 15), "keypad test connects");
	sleep(1);
	for (const char *p = "42#"; *p; p++) {
		meower_dtmf(call, *p);
		usleep(400000);
	}
	ev = wait_for(MEOWER_EV_CLOSED, 15);
	CHECK(ev && ev->call == call && ev->scode == 0, "keypad code accepted");

	/* Nobody is on the far side of 600, so there is nothing to hand over. */
	mark();
	call = meower_dial("600");
	CHECK(wait_for(MEOWER_EV_CONNECTED, 15), "call before a bad transfer");
	sleep(1);
	from = mark();
	meower_transfer(call, "604");
	CHECK(wait_for(MEOWER_EV_TRANSFER_FAILED, 15), "failed transfer is reported");
	sleep(1);
	CHECK(!seen_since(from, MEOWER_EV_CLOSED), "and the call stays up");
	meower_hangup(call);
	CHECK(wait_for(MEOWER_EV_CLOSED, 10), "then hangs up");

	/* 605 connects to another party, which is what gets transferred. */
	mark();
	call = meower_dial("605");
	CHECK(wait_for(MEOWER_EV_CONNECTED, 15), "call before transfer");
	sleep(1);
	from = mark();
	meower_transfer(call, "606");
	ev = wait_for(MEOWER_EV_CLOSED, 15);
	CHECK(ev && ev->call == call && !seen_since(from,
	      MEOWER_EV_TRANSFER_FAILED), "blind transfer");
	asterisk("channel request hangup all");
	sleep(1);

	/* Incoming calls. */
	mark();
	asterisk(incoming);
	ev = wait_for(MEOWER_EV_INCOMING, 15);
	CHECK(ev && ev->call > 0 && ev->peer[0], "incoming call rings");
	call = ev->call;
	from = mark();
	asterisk(incoming);
	sleep(3);
	CHECK(!seen_since(from, MEOWER_EV_INCOMING) &&
	      !seen_since(from, MEOWER_EV_CLOSED),
	      "a second caller gets busy");
	mark();
	meower_answer(call);
	ev = wait_for(MEOWER_EV_CONNECTED, 15);
	CHECK(ev && ev->call == call, "incoming call is answered");
	sleep(1);
	mark();
	asterisk("channel request hangup all");
	ev = wait_for(MEOWER_EV_CLOSED, 10);
	CHECK(ev && ev->call == call, "the other side hangs up");

	mark();
	asterisk(incoming);
	ev = wait_for(MEOWER_EV_INCOMING, 15);
	CHECK(ev, "rings again");
	call = ev->call;
	meower_hangup(call);
	ev = wait_for(MEOWER_EV_CLOSED, 10);
	CHECK(ev && ev->call == call, "incoming call is declined");

	mark();
	meower_reconnect();
	CHECK(wait_for(MEOWER_EV_REGISTERED, 15), "reconnects");

	/* Stop during a call. */
	mark();
	call = meower_dial("600");
	CHECK(wait_for(MEOWER_EV_CONNECTED, 15), "last call connects");
	meower_stop();
	CHECK(meower_dial("600") < 0, "stopped engine refuses calls");

	s.server = "bad server";
	err = meower_start(&s, on_event, NULL);
	CHECK(err != 0, "unsafe server name is rejected");

	printf("calltest passed\n");
	return 0;
}
