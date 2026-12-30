/*
 * "Who is free": the engine watches extensions while a real Asterisk changes
 * their state (see run.sh).
 *
 * usage: watch <server> <port> <transport> <ca-file|-> <asterisk.conf>
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "meower_engine.h"

static volatile int line700 = -1, line701 = -1, line999 = -1;
static volatile int registered;
static const char *conf;

static void on_event(const meower_event *ev, void *context)
{
	(void)context;
	if (ev->type == MEOWER_EV_REGISTERED)
		registered = 1;
	if (ev->type != MEOWER_EV_LINE)
		return;
	if (!strcmp(ev->peer_user, "700"))
		line700 = ev->count;
	if (!strcmp(ev->peer_user, "701"))
		line701 = ev->count;
	if (!strcmp(ev->peer_user, "999"))
		line999 = ev->count;
}

static void asterisk(const char *command)
{
	char line[1024];

	snprintf(line, sizeof(line), "asterisk -C '%s' -rx '%s' >/dev/null",
		 conf, command);
	if (system(line))
		fprintf(stderr, "asterisk command failed: %s\n", command);
}

#define CHECK(expr, what)                                              \
	do {                                                           \
		if (!(expr)) {                                         \
			printf("FAIL: %s (line %d; 700=%d 701=%d 999=%d)\n", \
			       what, __LINE__, line700, line701, line999); \
			meower_stop();                                 \
			exit(1);                                       \
		}                                                      \
		printf("ok: %s\n", what);                              \
		fflush(stdout);                                        \
	} while (0)

static int becomes(const volatile int *line, int state)
{
	for (int i = 0; i < 80 && *line != state; i++)
		usleep(100000);
	return *line == state;
}

int main(int argc, char *argv[])
{
	static const struct {
		const char *device_state;
		int line;
		const char *what;
	} steps[] = {
		{"RINGING", MEOWER_LINE_RINGING, "ringing is seen"},
		{"INUSE", MEOWER_LINE_BUSY, "a call is seen as busy"},
		{"ONHOLD", MEOWER_LINE_BUSY, "on hold counts as busy"},
		{"UNAVAILABLE", MEOWER_LINE_OFFLINE, "switched off is seen"},
		{"BUSY", MEOWER_LINE_BUSY, "do not disturb counts as busy"},
		{"NOT_INUSE", MEOWER_LINE_FREE, "free again is seen"},
	};
	char command[128];

	if (argc != 6) {
		fprintf(stderr, "usage: see watch.c\n");
		return 2;
	}
	conf = argv[5];
	meower_settings s = {
		.server = argv[1],
		.port = (uint16_t)atoi(argv[2]),
		.user = "110",
		.password = "test;pass\">word",
		.transport = argv[3],
		.srtp = MEOWER_SRTP_OFF,
		.verify_tls = strcmp(argv[4], "-") != 0,
		.ca_file = strcmp(argv[4], "-") ? argv[4] : NULL,
		.audio_source = "ausine,400",
		.audio_player = "aufile,/dev/null",
	};

	asterisk("devstate change Custom:700 NOT_INUSE");
	asterisk("devstate change Custom:701 INUSE");

	CHECK(!meower_start(&s, on_event, NULL), "engine starts");
	/* Asked for before registration has finished: it must still happen. */
	meower_watch("700 999");
	CHECK(becomes(&line700, MEOWER_LINE_FREE), "a free extension is seen");
	CHECK(registered, "after registering");

	for (size_t i = 0; i < sizeof(steps) / sizeof(steps[0]); i++) {
		snprintf(command, sizeof(command), "devstate change Custom:700 %s",
			 steps[i].device_state);
		asterisk(command);
		CHECK(becomes(&line700, steps[i].line), steps[i].what);
	}

	CHECK(line999 <= MEOWER_LINE_UNKNOWN, "an unknown number stays unknown");

	meower_watch("701");
	CHECK(becomes(&line701, MEOWER_LINE_BUSY), "a new list starts the new one");
	line700 = -1;
	asterisk("devstate change Custom:700 RINGING");
	sleep(2);
	CHECK(line700 == -1, "and stops the old one");

	meower_watch("");
	sleep(1);
	line701 = -1;
	asterisk("devstate change Custom:701 NOT_INUSE");
	sleep(2);
	CHECK(line701 == -1, "an empty list stops watching");

	meower_watch("700 701");
	CHECK(becomes(&line700, MEOWER_LINE_RINGING), "watching can start again");

	meower_stop();
	return 0;
}
