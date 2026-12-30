/* TLS must not register when the server certificate cannot be verified. */
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

#include "meower_engine.h"

static volatile int registered, failed;

static void on_event(const meower_event *ev, void *context)
{
	(void)context;
	if (ev->type == MEOWER_EV_REGISTERED)
		registered = 1;
	if (ev->type == MEOWER_EV_REGISTER_FAILED) {
		printf("ok: refused: %s\n", ev->text);
		failed = 1;
	}
}

int main(int argc, char *argv[])
{
	if (argc != 4) {
		fprintf(stderr, "usage: badcert <server> <port> <ca-file>\n");
		return 2;
	}
	meower_settings s = {
		.server = argv[1],
		.port = (uint16_t)atoi(argv[2]),
		.user = "111",
		.password = "test;pass\">word",
		.transport = "tls",
		.verify_tls = true,
		.ca_file = argv[3],
		.audio_source = "ausine,440",
		.audio_player = "aufile,/dev/null",
	};

	if (meower_start(&s, on_event, NULL))
		return 1;
	for (int i = 0; i < 150 && !failed && !registered; i++)
		usleep(100000);
	meower_stop();

	if (registered || !failed) {
		printf("FAIL: certificate was not rejected\n");
		return 1;
	}
	return 0;
}
