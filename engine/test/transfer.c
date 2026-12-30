/*
 * "Ask first": a second call to a colleague, then back to the caller or hand
 * over, against a real Asterisk (see run.sh).
 *
 * usage: transfer <server> <asterisk.conf> <rx.wav>
 */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "meower_engine.h"

/* What has happened to each call, by id. */
enum { N = 64 };
static volatile int connected[N], closed[N], scodes[N];
static volatile int failed;
static const char *conf, *rx;

static void on_event(const meower_event *ev, void *context)
{
	(void)context;
	if (ev->call <= 0 || ev->call >= N)
		return;
	if (ev->type == MEOWER_EV_CONNECTED)
		connected[ev->call] = 1;
	if (ev->type == MEOWER_EV_CLOSED) {
		scodes[ev->call] = ev->scode;
		closed[ev->call] = 1;
	}
	if (ev->type == MEOWER_EV_TRANSFER_FAILED)
		failed = 1;
}

#define CHECK(expr, what)                                       \
	do {                                                    \
		if (!(expr)) {                                  \
			printf("FAIL: %s (line %d)\n", what, __LINE__); \
			meower_stop();                          \
			exit(1);                                \
		}                                               \
		printf("ok: %s\n", what);                       \
		fflush(stdout);                                 \
	} while (0)

static int wait_for(const volatile int *flag)
{
	for (int i = 0; i < 80 && !*flag; i++)
		usleep(100000);
	return *flag;
}

/* How many lines of this Asterisk listing contain the text. */
static int listed(const char *command, const char *text)
{
	char path[1200], line[1400];
	int count = 0;
	FILE *f;

	snprintf(path, sizeof(path), "%s.list", rx);
	snprintf(line, sizeof(line), "asterisk -C '%s' -rx '%s' >'%s'", conf,
		 command, path);
	if (system(line))
		return -1;
	f = fopen(path, "r");
	while (f && fgets(line, sizeof(line), f))
		count += strstr(line, text) != NULL;
	if (f)
		fclose(f);
	return count;
}

static int channels(const char *text)
{
	return listed("core show channels concise", text);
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

/* Loudest sample received from this position of the recording on. */
static int loudness(long from)
{
	FILE *f = fopen(rx, "rb");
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

static int call(const char *number)
{
	int id = meower_dial(number);

	CHECK(id > 0 && wait_for(&connected[id]), "connected to the first person");
	sleep(1);
	return id;
}

static int ask(int first, const char *number)
{
	int id = meower_consult(first, number);

	CHECK(id > 0 && wait_for(&connected[id]), "then to the colleague");
	CHECK(!closed[first], "while the first waits");
	sleep(1);
	return id;
}

static void idle(void)
{
	sleep(2);
	CHECK(channels("!") == 0, "and no call is left on the server");
}

int main(int argc, char *argv[])
{
	char player[1100];
	int a, b;
	long back;

	if (argc != 4) {
		fprintf(stderr, "usage: see transfer.c\n");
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

	CHECK(!meower_start(&s, on_event, NULL), "engine starts");
	sleep(2);

	printf("== ask, then go back to the caller\n");
	a = call("600"); /* echoes, so hearing ourselves means audio flows both ways */
	CHECK(loudness(44) > 3000, "the first call is heard");
	b = ask(a, "604");
	CHECK(channels("!604!") == 1 && channels("PJSIP/110") == 2, "both calls are up");
	meower_hangup(b);
	CHECK(wait_for(&closed[b]), "the colleague's call ends");
	back = recorded();
	sleep(3);
	CHECK(!closed[a] && channels("PJSIP/110") == 1, "the first call is still there");
	CHECK(loudness(back) > 3000, "and is taken off hold");
	meower_hangup(a);
	CHECK(wait_for(&closed[a]), "hang up");
	idle();

	printf("== the colleague is busy\n");
	a = call("600");
	b = meower_consult(a, "601");
	CHECK(wait_for(&closed[b]) && scodes[b] == 486, "busy is reported");
	back = recorded();
	sleep(3);
	CHECK(!closed[a] && loudness(back) > 3000, "and the first call resumes");
	meower_hangup(a);
	idle();

	printf("== hand over\n");
	a = call("605"); /* rings through to a second channel, like a person */
	b = ask(a, "606");
	meower_complete_transfer(a);
	CHECK(wait_for(&closed[a]) && wait_for(&closed[b]), "both of our calls end");
	sleep(2);
	CHECK(!failed, "the transfer is accepted");
	CHECK(channels("PJSIP/110") == 0, "we are out of it");
	CHECK(channels("Up") >= 2, "and the two of them stay connected");
	snprintf(player, sizeof(player), "asterisk -C '%s' -rx 'channel request hangup all' >/dev/null", conf);
	CHECK(!system(player), "the others hang up");
	idle();

	printf("== the caller gives up while we ask\n");
	a = call("611"); /* hangs up after a few seconds */
	b = ask(a, "604");
	CHECK(wait_for(&closed[a]), "the caller hangs up");
	sleep(2);
	CHECK(!closed[b] && channels("PJSIP/110") == 1, "the colleague stays on the line");
	meower_hangup(b);
	CHECK(wait_for(&closed[b]), "until we hang up");
	idle();

	printf("== end everything\n");
	a = call("600");
	b = ask(a, "604");
	meower_hangup(a);
	CHECK(wait_for(&closed[a]) && wait_for(&closed[b]), "hanging up the first ends both");
	idle();

	printf("== and it can be used again\n");
	a = call("600");
	meower_hangup(a);
	CHECK(wait_for(&closed[a]), "a new call works afterwards");

	meower_stop();
	return 0;
}
