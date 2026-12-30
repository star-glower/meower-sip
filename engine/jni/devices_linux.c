/* Linux: what PulseAudio or PipeWire offers. See devices.h. */
#include <pulse/pulseaudio.h>
#include <stdio.h>
#include <string.h>

#include "devices.h"

struct listing {
	char *out;
	size_t size;
	int waiting;
};

static void add(struct listing *list, const char *kind, const char *id,
		const char *name)
{
	size_t used = strlen(list->out);

	snprintf(list->out + used, list->size - used, "%s\tpulse,%s\t%s\n",
		 kind, id, name && name[0] ? name : id);
}

static void on_source(pa_context *context, const pa_source_info *info, int end,
		      void *arg)
{
	struct listing *list = arg;
	(void)context;

	if (end)
		list->waiting--;
	else if (info->monitor_of_sink == PA_INVALID_INDEX)
		add(list, "in", info->name, info->description);
}

static void on_sink(pa_context *context, const pa_sink_info *info, int end,
		    void *arg)
{
	struct listing *list = arg;
	(void)context;

	if (end)
		list->waiting--;
	else
		add(list, "out", info->name, info->description);
}

void meower_list_devices(char *out, size_t size)
{
	struct listing list = {out, size, 2};
	pa_mainloop *loop = pa_mainloop_new();
	pa_context *context =
		pa_context_new(pa_mainloop_get_api(loop), "Meower SIP");
	pa_context_state_t state = PA_CONTEXT_FAILED;

	out[0] = '\0';
	if (pa_context_connect(context, NULL, PA_CONTEXT_NOAUTOSPAWN, NULL) < 0)
		goto out;
	do {
		if (pa_mainloop_iterate(loop, 1, NULL) < 0)
			goto out;
		state = pa_context_get_state(context);
	} while (PA_CONTEXT_IS_GOOD(state) && state != PA_CONTEXT_READY);
	if (state != PA_CONTEXT_READY)
		goto out;

	pa_operation_unref(
		pa_context_get_source_info_list(context, on_source, &list));
	pa_operation_unref(
		pa_context_get_sink_info_list(context, on_sink, &list));
	while (list.waiting > 0 &&
	       PA_CONTEXT_IS_GOOD(pa_context_get_state(context))) {
		if (pa_mainloop_iterate(loop, 1, NULL) < 0)
			break;
	}
	pa_context_disconnect(context);
out:
	pa_context_unref(context);
	pa_mainloop_free(loop);
}
