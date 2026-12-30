/*
 * What only computers need: choosing the microphone and the speaker, see
 * DesktopAudio.kt. Everything else is in jni.c.
 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>

#ifdef _WIN32
#include <windows.h>
#include <dpapi.h>
#include <dwmapi.h>
#endif

#include "devices.h"
#include "meower_engine.h"

#define NATIVE(ret, name) \
	JNIEXPORT ret JNICALL Java_io_github_starglower_meowersip_engine_DesktopAudio_##name

static char *copy(JNIEnv *env, jbyteArray bytes)
{
	jsize size = (*env)->GetArrayLength(env, bytes);
	char *out = calloc(1, (size_t)size + 1);

	if (out && size)
		(*env)->GetByteArrayRegion(env, bytes, 0, size, (jbyte *)out);
	return out;
}

NATIVE(jbyteArray, devices)(JNIEnv *env, jclass class)
{
	static const size_t size = 16384;
	char *text = calloc(1, size);
	jbyteArray out = NULL;
	(void)class;

	if (text) {
		meower_list_devices(text, size);
		out = (*env)->NewByteArray(env, (jsize)strlen(text));
		if (out)
			(*env)->SetByteArrayRegion(env, out, 0,
						   (jsize)strlen(text),
						   (const jbyte *)text);
	}
	free(text);
	return out;
}

NATIVE(void, use)(JNIEnv *env, jclass class, jbyteArray source,
		  jbyteArray player)
{
	char *in = copy(env, source), *out = copy(env, player);
	(void)class;

	if (in && out)
		meower_set_audio(in, out);
	free(in);
	free(out);
}

/*
 * Encrypts with a key that Windows ties to the person's own login, or
 * decrypts. NULL when it fails, and on other systems, which have a keychain.
 */
NATIVE(jbyteArray, protect)(JNIEnv *env, jclass class, jbyteArray bytes,
			    jboolean open)
{
	jbyteArray out = NULL;
	(void)class;
#ifdef _WIN32
	jsize size = (*env)->GetArrayLength(env, bytes);
	jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
	DATA_BLOB in = {(DWORD)size, (BYTE *)data}, result = {0, NULL};
	BOOL done = open ? CryptUnprotectData(&in, NULL, NULL, NULL, NULL,
					      CRYPTPROTECT_UI_FORBIDDEN,
					      &result)
			 : CryptProtectData(&in, L"Meower SIP", NULL, NULL,
					    NULL, CRYPTPROTECT_UI_FORBIDDEN,
					    &result);

	if (done) {
		out = (*env)->NewByteArray(env, (jsize)result.cbData);
		if (out)
			(*env)->SetByteArrayRegion(env, out, 0,
						   (jsize)result.cbData,
						   (jbyte *)result.pbData);
		SecureZeroMemory(result.pbData, result.cbData);
		LocalFree(result.pbData);
	}
	(*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
#else
	(void)env;
	(void)bytes;
	(void)open;
#endif
	return out;
}

/* Gives the title bar the colour of the window (0xRRGGBB). Windows 11 only. */
NATIVE(void, colorTitleBar)(JNIEnv *env, jclass class, jlong window,
			    jboolean dark, jint color)
{
	(void)env;
	(void)class;
#ifdef _WIN32
	HWND handle = (HWND)(intptr_t)window;
	BOOL is_dark = dark;
	COLORREF caption = RGB((color >> 16) & 255, (color >> 8) & 255,
			       color & 255);

	(void)DwmSetWindowAttribute(handle, 20 /* DWMWA_USE_IMMERSIVE_DARK_MODE */,
				    &is_dark, sizeof(is_dark));
	(void)DwmSetWindowAttribute(handle, 35 /* DWMWA_CAPTION_COLOR */,
				    &caption, sizeof(caption));
#else
	(void)window;
	(void)dark;
	(void)color;
#endif
}
