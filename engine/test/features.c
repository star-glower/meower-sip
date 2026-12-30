/*
 * The server features in companion/, seen from the app's side (see run.sh):
 * ringing a closed app, Ask Reason for Calling and Live Voicemail.
 *
 * usage: features <server> <asterisk.conf> <rx.wav>
 */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "meower_engine.h"

static volatile int incoming, connected, closed, ask_line;
static char caller[128];
static const char *conf, *rx;

static void on_event(const meower_event *ev, void *context)
{
	(void)context;
	if (ev->type == MEOWER_EV_INCOMING) {
		snprintf(caller, sizeof(caller), "%s", ev->peer_name);
		incoming = ev->call;
	}
	if (ev->type == MEOWER_EV_CONNECTED)
		connected = ev->call;
	if (ev->type == MEOWER_EV_CLOSED)
		closed = ev->call;
	if (ev->type == MEOWER_EV_LINE && !strcmp(ev->peer_user, "*275"))
		ask_line = ev->count != MEOWER_LINE_UNKNOWN;
}

static void asterisk(const char *command, const char *redirect)
{
	char line[1400];

	snprintf(line, sizeof(line), "asterisk -C '%s' -rx '%s' %s", conf, command, redirect);
	if (system(line))
		fprintf(stderr, "asterisk command failed: %s\n", command);
}

#define CHECK(expr, what)                                       \
	do {                                                    \
		if (!(expr)) {                                  \
			printf("FAIL: %s (line %d, caller \"%s\")\n", what, __LINE__, caller); \
			meower_stop();                          \
			exit(1);                                \
		}                                               \
		printf("ok: %s\n", what);                       \
		fflush(stdout);                                 \
	} while (0)

static int wait_for(const volatile int *flag, int seconds)
{
	for (int i = 0; i < seconds * 10 && !*flag; i++)
		usleep(100000);
	return *flag;
}

/* A test caller: "extension" in the [callers] context, playing "app" once answered. */
static void call_in(const char *extension, const char *app)
{
	char command[256];

	incoming = connected = closed = 0;
	caller[0] = '\0';
	remove(rx);
	snprintf(command, sizeof(command), "channel originate Local/%s@callers application %s", extension, app);
	asterisk(command, ">/dev/null 2>&1 &");
}

static void hang_up_everything(void)
{
	asterisk("channel request hangup all", ">/dev/null");
	sleep(2);
}

static long recorded(void)
{
	FILE *f = fopen(rx, "rb");
	long size = 0;

	if (f && !fseek(f, 0, SEEK_END))
		size = ftell(f);
	if (f)
		fclose(f);
	return size > 44 ? size : 44;
}

/* Loudest sample in a recording from this position on. */
static int loudest(const char *path, long from)
{
	FILE *f = fopen(path, "rb");
	int peak = 0;
	short sample;

	if (!f)
		return 0;
	if (!fseek(f, from, SEEK_SET)) {
		while (fread(&sample, sizeof(sample), 1, f) == 1) {
			if (abs(sample) > peak)
				peak = abs(sample);
		}
	}
	fclose(f);
	return peak;
}

/* Loudest sample the app received from this position in the recording on. */
static int loudness(long from)
{
	return loudest(rx, from);
}

static long size_of(const char *path)
{
	FILE *f = fopen(path, "rb");
	long size = 0;

	if (f && !fseek(f, 0, SEEK_END))
		size = ftell(f);
	if (f)
		fclose(f);
	return size;
}

static bool dialplan_is_running(const char *application)
{
	char path[1200], line[1400];
	bool found = false;
	FILE *f;

	snprintf(path, sizeof(path), "%s.channels", rx);
	snprintf(line, sizeof(line), ">'%s'", path);
	asterisk("core show channels concise", line);
	f = fopen(path, "r");
	while (f && fgets(line, sizeof(line), f))
		found |= strstr(line, application) != NULL;
	if (f)
		fclose(f);
	return found;
}

static void answer_and_listen(void)
{
	meower_answer(incoming);
	CHECK(wait_for(&connected, 8), "the call is answered");
}

int main(int argc, char *argv[])
{
	char player[1100];

	if (argc != 4) {
		fprintf(stderr, "usage: see features.c\n");
		return 2;
	}
	conf = argv[2];
	rx = argv[3];
	snprintf(player, sizeof(player), "aufile,%s", rx);
	meower_settings s = {
		.server = argv[1],
		.port = 15060,
		.user = "110",
		.password = "test;pass\">word",
		.transport = "udp",
		.srtp = MEOWER_SRTP_OFF,
		.audio_source = "ausine,400",
		.audio_player = player,
	};

	printf("== a call while the app is closed\n");
	call_in("closed", "Echo");
	sleep(3); /* the person sees the alert and opens the app */
	CHECK(!meower_start(&s, on_event, NULL), "engine starts");
	CHECK(wait_for(&incoming, 15), "the waiting call reaches the app after it signs in");
	answer_and_listen();
	meower_hangup(connected);
	sleep(1);

	printf("== ask reason for calling\n");
	call_in("screened", "Milliwatt");
	CHECK(wait_for(&incoming, 25), "the phone rings after the caller has spoken");
	CHECK(!strcmp(caller, "[meower-screen] Ann, \"the\" Baker & Co; 100%"), "marked for the app, name intact");
	answer_and_listen();
	sleep(8);
	CHECK(!closed && loudness(44) > 3000, "the reason is played, then the caller is connected");
	meower_hangup(connected);
	sleep(1);
	hang_up_everything();

	call_in("screened", "Milliwatt");
	CHECK(wait_for(&incoming, 25), "rings again");
	answer_and_listen();
	sleep(1);
	meower_dtmf(connected, '3');
	CHECK(wait_for(&closed, 10), "3 declines");
	hang_up_everything();

	call_in("screened", "Milliwatt");
	CHECK(wait_for(&incoming, 25), "rings again");
	answer_and_listen();
	sleep(1);
	asterisk("database put meower-live 110 1", ">/dev/null");
	incoming = 0;
	meower_dtmf(connected, '2');
	CHECK(wait_for(&closed, 10), "2 lets go of the call");
	sleep(16); /* past the greeting, so that something is recorded */
	CHECK(!incoming, "without ringing again for live voicemail");
	CHECK(dialplan_is_running("VoiceMail"), "and the caller reaches voicemail");
	hang_up_everything();

	call_in("screened", "Playback silence/10&silence/10");
	CHECK(wait_for(&incoming, 30), "a silent caller still rings through");
	CHECK(!strcmp(caller, "Ann, \"the\" Baker & Co; 100%"), "as an ordinary call");
	meower_hangup(incoming);
	sleep(1);
	hang_up_everything();

	/* Nobody answers: now live voicemail takes over. Ringing lasts 45 seconds. */
	call_in("screened", "Milliwatt");
	CHECK(wait_for(&incoming, 25), "rings once more");
	incoming = 0;
	CHECK(wait_for(&closed, 60), "until nobody has answered");
	CHECK(wait_for(&incoming, 10) && !strncmp(caller, "[meower-live] ", 14),
	      "then rings as live voicemail");
	meower_hangup(incoming);
	sleep(1);
	hang_up_everything();
	asterisk("database del meower-live 110", ">/dev/null");

	printf("== the Ask reason button\n");
	meower_watch("*275");
	CHECK(wait_for(&ask_line, 10), "the server says the button can work");
	char heard[1200], command[1300];
	snprintf(heard, sizeof(heard), "%s.heard.wav", rx);
	snprintf(command, sizeof(command), "dialplan set global MW_HEARD %s", heard);
	asterisk(command, ">/dev/null");
	call_in("direct", "Milliwatt");
	CHECK(wait_for(&incoming, 10), "an ordinary call rings");
	meower_mute(incoming, true); /* before answering, as the app does */
	answer_and_listen();
	sleep(2);
	CHECK(size_of(heard) > 8000 && loudest(heard, 44) < 500, "the caller hears nothing from the phone");
	int first = connected;
	incoming = closed = 0;
	meower_transfer(first, "*275110");
	CHECK(wait_for(&closed, 10), "the call is handed to the server");
	CHECK(wait_for(&incoming, 30), "and rings again once the caller has said why");
	CHECK(!strcmp(caller, "[meower-screen] Ann, \"the\" Baker & Co; 100%"), "marked for the app");
	connected = closed = 0;
	remove(rx);
	answer_and_listen();
	sleep(8);
	CHECK(!closed && loudness(44) > 3000, "the reason is played, then the two are connected");
	meower_hangup(connected);
	sleep(1);
	hang_up_everything();

	printf("== live voicemail\n");
	call_in("live", "Milliwatt");
	CHECK(wait_for(&incoming, 10), "the phone rings while the caller leaves a message");
	CHECK(!strcmp(caller, "[meower-live] Ann, \"the\" Baker & Co; 100%"), "marked for the app");
	answer_and_listen();
	sleep(16); /* past the greeting */
	CHECK(loudness(44) > 3000, "the caller is heard live");
	CHECK(dialplan_is_running("VoiceMail") && dialplan_is_running("ChanSpy"), "while the message is recorded");
	meower_mute(connected, true); /* the app listens with its mic off */
	sleep(1);
	meower_dtmf(connected, '1');
	sleep(1);
	meower_mute(connected, false);
	sleep(2);
	long picked_up = recorded();
	sleep(3);
	CHECK(!closed && loudness(picked_up) > 3000, "1 picks up the call");
	CHECK(!dialplan_is_running("VoiceMail") && !dialplan_is_running("ChanSpy"),
	      "and ends the recording");
	hang_up_everything();
	CHECK(wait_for(&closed, 5), "the call ends with the caller");

	call_in("live", "Wait 3");
	CHECK(wait_for(&incoming, 10), "rings for another message");
	CHECK(wait_for(&closed, 8), "and stops ringing when the caller hangs up");

	meower_stop();
	return 0;
}
