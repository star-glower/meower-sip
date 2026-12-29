/* Proves that the static engine links, loads its modules and has working TLS. */
#include <stdio.h>
#include <string.h>

#include <re.h>
#include <baresip.h>

#define CHECK(expr, what)                                          \
	do {                                                       \
		if (!(expr)) {                                     \
			fprintf(stderr, "FAIL: %s\n", (what));     \
			return 1;                                  \
		}                                                  \
		printf("ok: %s\n", (what));                        \
	} while (0)

int main(void)
{
	static const char *const modules[] = {
		"g711", "libg722", "opus", "auconv", "auresamp", "srtp",
		"dtls_srtp", "ice", "stun", "turn", "mwi"
	};
	static const char conf[] = "audio_player\t,\naudio_source\t,\n";
	struct tls *tls = NULL;
	size_t i;

	CHECK(libre_init() == 0, "libre starts");
	CHECK(conf_configure_buf((const uint8_t *)conf, strlen(conf)) == 0,
	      "configuration loads");
	CHECK(baresip_init(conf_config()) == 0, "baresip starts");

	for (i = 0; i < sizeof(modules) / sizeof(modules[0]); i++)
		CHECK(module_load(".", modules[i]) == 0, modules[i]);

	CHECK(aucodec_find(baresip_aucodecl(), "PCMA", 8000, 1), "G.711 A-law");
	CHECK(aucodec_find(baresip_aucodecl(), "PCMU", 8000, 1), "G.711 mu-law");
	CHECK(aucodec_find(baresip_aucodecl(), "G722", 16000, 1), "G.722");
	CHECK(aucodec_find(baresip_aucodecl(), "opus", 48000, 2), "Opus");

	CHECK(tls_alloc(&tls, TLS_METHOD_TLS, NULL, NULL) == 0, "TLS is available");
	mem_deref(tls);

	module_app_unload();
	conf_close();
	baresip_close();
	mod_close();
	libre_close();

	puts("engine smoke test passed");
	return 0;
}
