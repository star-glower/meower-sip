/*
 * The features as the FreePBX module sets them up, with real calls through FreePBX's own
 * dialplan. For a test server only; test-calls.sh runs it.
 *
 * usage: test-calls <server> <port> <secret of 110> <rx.wav> ask|live|closed
 */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "meower_engine.h"

static volatile int incoming, connected, closed, ask_line;
static char caller[128];
static const char *conf = "/etc/asterisk/asterisk.conf", *rx;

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

/* A caller inside FreePBX, playing "app" once answered. */
static void call_in(const char *extension, const char *app)
{
	char command[256];

	incoming = connected = closed = 0;
	caller[0] = '\0';
	remove(rx);
	snprintf(command, sizeof(command), "channel originate Local/%s@from-internal application %s", extension, app);
	asterisk(command, ">/dev/null 2>&1 &");
}

static void hang_up_everything(void)
{
	asterisk("channel request hangup all", ">/dev/null");
	sleep(2);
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

	if (argc != 6) {
		fprintf(stderr, "usage: see test-calls.c\n");
		return 2;
	}
	rx = argv[4];
	snprintf(player, sizeof(player), "aufile,%s", rx);
	meower_settings s = {
		.server = argv[1],
		.port = (uint16_t)atoi(argv[2]),
		.user = "110",
		.password = argv[3],
		.transport = "udp",
		.srtp = MEOWER_SRTP_OFF,
		.audio_source = "ausine,400",
		.audio_player = player,
	};

	hang_up_everything(); /* whatever an earlier, failed run left behind */
	if (!strcmp(argv[5], "closed")) {
		call_in("110", "Echo");
		sleep(4); /* the person sees the alert and opens the app */
		CHECK(!meower_start(&s, on_event, NULL), "the app opens");
		CHECK(wait_for(&incoming, 15), "and the waiting call rings");
		answer_and_listen();
		sleep(2);
		CHECK(!closed, "and stays connected");
	} else if (!strcmp(argv[5], "live")) {
		CHECK(!meower_start(&s, on_event, NULL), "the app is open");
		sleep(2);
		call_in("110", "Milliwatt");
		CHECK(wait_for(&incoming, 10), "a call rings");
		/* The live call can come in the moment the first one ends. */
		int first = incoming;
		for (int i = 0; i < 600 && incoming == first; i++)
			usleep(100000);
		CHECK(incoming != first && !strncmp(caller, "[meower-live]", 13),
		      "nobody answers, so it rings as live voicemail");
		sleep(1);
		closed = 0;
		answer_and_listen();
		sleep(12); /* past the greeting */
		CHECK(loudness(44) > 3000, "the caller is heard live");
		CHECK(dialplan_is_running("VoiceMail"), "while the message is recorded");
		meower_dtmf(connected, '1');
		sleep(3);
		CHECK(!dialplan_is_running("VoiceMail"), "1 ends the recording");
		sleep(2);
		CHECK(!closed, "and the caller is on the line");
	} else {
		CHECK(!meower_start(&s, on_event, NULL), "the app is open");
		sleep(1);
		meower_watch("*275");
		CHECK(wait_for(&ask_line, 10), "FreePBX says the Ask reason button can work");
		call_in("110", "Milliwatt");
		CHECK(wait_for(&incoming, 10), "a call rings");
		meower_mute(incoming, true);
		answer_and_listen();
		sleep(1);
		int first = connected;
		incoming = closed = 0;
		meower_transfer(first, "*275110");
		CHECK(wait_for(&closed, 10), "the call is handed to FreePBX");
		CHECK(wait_for(&incoming, 40), "and rings again once the caller has said why");
		CHECK(!strncmp(caller, "[meower-screen]", 15), "marked for the app");
		connected = closed = 0;
		remove(rx);
		answer_and_listen();
		sleep(8);
		CHECK(!closed && loudness(44) > 3000, "the reason is played, then the two are connected");
	}
	hang_up_everything();
	meower_stop();
	return 0;
}
