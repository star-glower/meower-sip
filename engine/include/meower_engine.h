/*
 * The whole public surface of the SIP engine, in plain C so that Swift and
 * JNI can use it. libre and baresip stay private to engine/bridge.
 *
 * The engine runs on its own thread. Every function here may be called from
 * any thread, but start and stop must not be called at the same time.
 * One account and one call at a time, plus a second one to a colleague while
 * asking them before a transfer; a second incoming call gets "busy".
 */
#pragma once

#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

enum meower_srtp {
	MEOWER_SRTP_OFF = 0,
	MEOWER_SRTP_OPTIONAL = 1, /* encrypt audio when the server agrees */
	MEOWER_SRTP_REQUIRED = 2,
};

typedef struct {
	const char *server;       /* host name or IP address */
	uint16_t port;            /* 0 = default for the transport */
	const char *user;         /* extension */
	const char *auth_user;    /* NULL or "" = same as user */
	const char *password;
	const char *transport;    /* "tls", "tcp" or "udp" */
	enum meower_srtp srtp;
	bool verify_tls;          /* check the server certificate */
	const char *ca_file;      /* PEM file with trusted root certificates */
	const char *audio_source; /* "module,device"; NULL = the system's */
	const char *audio_player;
} meower_settings;

enum meower_event_type {
	MEOWER_EV_REGISTERING = 0,
	MEOWER_EV_REGISTERED,
	MEOWER_EV_REGISTER_FAILED, /* text: reason */
	MEOWER_EV_INCOMING,        /* call, peer_user, peer_name */
	MEOWER_EV_RINGING,         /* outgoing call is ringing */
	MEOWER_EV_EARLY_MEDIA,     /* outgoing call plays audio before answer */
	MEOWER_EV_CONNECTED,       /* call, secure */
	MEOWER_EV_CLOSED,          /* call, scode, text */
	MEOWER_EV_TRANSFER_FAILED, /* call, text */
	MEOWER_EV_AUDIO_FLOWING,   /* the first audio packets arrived */
	MEOWER_EV_SECURE,          /* call: audio is encrypted */
	MEOWER_EV_AUDIO_ERROR,     /* call, text */
	MEOWER_EV_VOICEMAIL,       /* count: new messages */
	MEOWER_EV_LOG,             /* text: one diagnostic line */
	MEOWER_EV_LINE,            /* peer_user: watched extension, count: meower_line */
};

/* What a watched extension is doing. */
enum meower_line {
	MEOWER_LINE_UNKNOWN = 0, /* the server does not say */
	MEOWER_LINE_FREE,
	MEOWER_LINE_RINGING,
	MEOWER_LINE_BUSY,
	MEOWER_LINE_OFFLINE,
};

typedef struct {
	enum meower_event_type type;
	int call;              /* id of the call, 0 if not about a call */
	int scode;             /* SIP status code, 0 if none */
	int count;
	bool secure;
	const char *text;      /* valid only during the callback */
	const char *peer_user;
	const char *peer_name;
} meower_event;

/* Called on the engine thread. Copy what you need and return quickly. */
typedef void (*meower_event_handler)(const meower_event *event, void *context);

/* Starts the engine and registers. Returns 0 or an errno value. */
int meower_start(const meower_settings *settings, meower_event_handler handler,
		 void *context);
/* Hangs up, unregisters and stops the engine thread. Blocks until done. */
void meower_stop(void);

/* Returns the new call id, or a negative errno value. */
int meower_dial(const char *number);
void meower_answer(int call);
void meower_hangup(int call);
void meower_hold(int call, bool hold);
void meower_mute(int call, bool mute);
void meower_dtmf(int call, char key);
void meower_transfer(int call, const char *number);

/*
 * Asking first: puts "call" on hold and dials "number". Returns the id of this
 * second call, which reports RINGING, CONNECTED and CLOSED like any other.
 * When it closes, "call" is taken off hold again. If "call" is the one that
 * closes, the second call carries on as the only one.
 */
int meower_consult(int call, const char *number);
/* Joins the two once the second call is connected; both then close. */
void meower_complete_transfer(int call);

/*
 * Asks the server to report what these extensions are doing ("110 111 205").
 * Each call replaces the list; "" stops watching. At most MEOWER_MAX_WATCHED
 * are followed. Call it after meower_start.
 */
#define MEOWER_MAX_WATCHED 60
void meower_watch(const char *numbers);

/* Reopens microphone and speaker, after iOS activates the audio session. */
void meower_audio_restart(void);
/* Changes both for this and later calls: "module,device", or NULL for the system's. */
void meower_set_audio(const char *source, const char *player);
/* Re-opens the network connection and registers again. */
void meower_reconnect(void);
/* Runs whatever became due while the device slept (Android). */
void meower_wake(void);

#ifdef __cplusplus
}
#endif
