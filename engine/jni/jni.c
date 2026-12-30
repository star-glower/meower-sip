/*
 * Kotlin's way into engine/bridge, see SipEngine.kt. Text crosses as UTF-8
 * bytes, because JNI strings use an encoding of their own.
 */
#include <errno.h>
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#include "meower_engine.h"

#define NATIVE(ret, name) \
	JNIEXPORT ret JNICALL Java_io_github_starglower_meowersip_engine_NativeEngine_##name

/* Android and computers disagree about the type of one argument. */
#ifdef __ANDROID__
#define ATTACHED
#else
#define ATTACHED (void **)
#endif

static JavaVM *vm;
static jclass receiver;
static jmethodID on_event;
static pthread_key_t attached;

static void detach(void *env)
{
	(void)env;
	(*vm)->DetachCurrentThread(vm);
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *java, void *reserved)
{
	JNIEnv *env;
	jclass class;
	(void)reserved;

	vm = java;
	if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK)
		return JNI_ERR;

	/* Looked up here: the engine's own thread cannot see the app's classes. */
	class = (*env)->FindClass(
		env, "io/github/starglower/meowersip/engine/NativeEngine");
	if (!class)
		return JNI_ERR;
	receiver = (*env)->NewGlobalRef(env, class);
	on_event = (*env)->GetStaticMethodID(env, class, "onEvent",
					     "(IIII[B[B[B)V");
	if (!receiver || !on_event || pthread_key_create(&attached, detach))
		return JNI_ERR;

	return JNI_VERSION_1_6;
}

static jbyteArray bytes_of(JNIEnv *env, const char *text)
{
	jsize size = text ? (jsize)strlen(text) : 0;
	jbyteArray out = (*env)->NewByteArray(env, size);

	if (out && size)
		(*env)->SetByteArrayRegion(env, out, 0, size,
					   (const jbyte *)text);
	return out;
}

/* Runs on the engine thread, which stays attached until it ends. */
static void forward(const meower_event *ev, void *context)
{
	JNIEnv *env = pthread_getspecific(attached);
	(void)context;

	if (!env) {
		if ((*vm)->AttachCurrentThread(vm, ATTACHED &env, NULL) != JNI_OK)
			return;
		(void)pthread_setspecific(attached, env);
	}
	if ((*env)->PushLocalFrame(env, 8))
		return;
	(*env)->CallStaticVoidMethod(env, receiver, on_event, (jint)ev->type,
				     (jint)ev->call, (jint)ev->scode,
				     (jint)ev->count, bytes_of(env, ev->text),
				     bytes_of(env, ev->peer_user),
				     bytes_of(env, ev->peer_name));
	if ((*env)->ExceptionCheck(env)) {
		(*env)->ExceptionDescribe(env);
		(*env)->ExceptionClear(env);
	}
	(*env)->PopLocalFrame(env, NULL);
}

/* The caller frees the copy. */
static char *copy(JNIEnv *env, jbyteArray bytes)
{
	jsize size = bytes ? (*env)->GetArrayLength(env, bytes) : 0;
	char *out = calloc(1, (size_t)size + 1);

	if (out && size)
		(*env)->GetByteArrayRegion(env, bytes, 0, size, (jbyte *)out);
	return out;
}

NATIVE(jint, start)(JNIEnv *env, jclass class, jbyteArray server, jint port,
		    jbyteArray user, jbyteArray auth_user, jbyteArray password,
		    jbyteArray transport, jint srtp, jboolean verify,
		    jbyteArray ca_file)
{
	char *text[] = {
		copy(env, server),   copy(env, user),	   copy(env, auth_user),
		copy(env, password), copy(env, transport), copy(env, ca_file),
	};
	meower_settings settings = {
		.server = text[0],
		.port = (uint16_t)port,
		.user = text[1],
		.auth_user = text[2],
		.password = text[3],
		.transport = text[4],
		.srtp = (enum meower_srtp)srtp,
		.verify_tls = verify,
		.ca_file = text[5],
	};
	int err = meower_start(&settings, forward, NULL);
	(void)class;

	for (size_t i = 0; i < sizeof(text) / sizeof(text[0]); i++)
		free(text[i]);
	return err;
}

NATIVE(void, stop)(JNIEnv *env, jclass class)
{
	(void)env;
	(void)class;
	meower_stop();
}

NATIVE(jint, dial)(JNIEnv *env, jclass class, jbyteArray number)
{
	char *text = copy(env, number);
	int id = text ? meower_dial(text) : -ENOMEM;
	(void)class;

	free(text);
	return id;
}

NATIVE(void, answer)(JNIEnv *env, jclass class, jint call)
{
	(void)env;
	(void)class;
	meower_answer(call);
}

NATIVE(void, hangUp)(JNIEnv *env, jclass class, jint call)
{
	(void)env;
	(void)class;
	meower_hangup(call);
}

NATIVE(void, hold)(JNIEnv *env, jclass class, jint call, jboolean hold)
{
	(void)env;
	(void)class;
	meower_hold(call, hold);
}

NATIVE(void, mute)(JNIEnv *env, jclass class, jint call, jboolean mute)
{
	(void)env;
	(void)class;
	meower_mute(call, mute);
}

NATIVE(void, digit)(JNIEnv *env, jclass class, jint call, jint digit)
{
	(void)env;
	(void)class;
	meower_dtmf(call, (char)digit);
}

NATIVE(void, transfer)(JNIEnv *env, jclass class, jint call, jbyteArray number)
{
	char *text = copy(env, number);
	(void)class;

	if (text)
		meower_transfer(call, text);
	free(text);
}

NATIVE(jint, consult)(JNIEnv *env, jclass class, jint call, jbyteArray number)
{
	char *text = copy(env, number);
	int id = text ? meower_consult(call, text) : -ENOMEM;
	(void)class;

	free(text);
	return id;
}

NATIVE(void, completeTransfer)(JNIEnv *env, jclass class, jint call)
{
	(void)env;
	(void)class;
	meower_complete_transfer(call);
}

NATIVE(void, watch)(JNIEnv *env, jclass class, jbyteArray numbers)
{
	char *text = copy(env, numbers);
	(void)class;

	if (text)
		meower_watch(text);
	free(text);
}

NATIVE(void, reconnect)(JNIEnv *env, jclass class)
{
	(void)env;
	(void)class;
	meower_reconnect();
}

NATIVE(void, wake)(JNIEnv *env, jclass class)
{
	(void)env;
	(void)class;
	meower_wake();
}
