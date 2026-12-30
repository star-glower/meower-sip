/* macOS: what the sound settings list. See devices.h. */
#include <CoreAudio/CoreAudio.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "devices.h"

static bool has_streams(AudioDeviceID device, AudioObjectPropertyScope scope)
{
	AudioObjectPropertyAddress streams = {
		kAudioDevicePropertyStreams, scope,
		kAudioObjectPropertyElementMain};
	UInt32 size = 0;

	return AudioObjectGetPropertyDataSize(device, &streams, 0, NULL,
					      &size) == noErr && size > 0;
}

void meower_list_devices(char *out, size_t size)
{
	AudioObjectPropertyAddress all = {kAudioHardwarePropertyDevices,
					  kAudioObjectPropertyScopeGlobal,
					  kAudioObjectPropertyElementMain};
	AudioObjectPropertyAddress called = {kAudioObjectPropertyName,
					     kAudioObjectPropertyScopeGlobal,
					     kAudioObjectPropertyElementMain};
	UInt32 bytes = 0;
	AudioDeviceID *devices;

	out[0] = '\0';
	if (AudioObjectGetPropertyDataSize(kAudioObjectSystemObject, &all, 0,
					   NULL, &bytes) != noErr || !bytes)
		return;
	devices = malloc(bytes);
	if (!devices || AudioObjectGetPropertyData(kAudioObjectSystemObject,
						   &all, 0, NULL, &bytes,
						   devices) != noErr)
		goto out;

	for (size_t i = 0; i < bytes / sizeof(*devices); i++) {
		CFStringRef text = NULL;
		UInt32 length = sizeof(text);
		char name[128];

		if (AudioObjectGetPropertyData(devices[i], &called, 0, NULL,
					       &length, &text) != noErr || !text)
			continue;
		/* The engine finds a device by this name. */
		if (CFStringGetCString(text, name, sizeof(name),
				       kCFStringEncodingUTF8)) {
			size_t used = strlen(out);

			if (has_streams(devices[i], kAudioObjectPropertyScopeInput))
				snprintf(out + used, size - used,
					 "in\tcoreaudio,%s\t%s\n", name, name);
			used = strlen(out);
			if (has_streams(devices[i], kAudioObjectPropertyScopeOutput))
				snprintf(out + used, size - used,
					 "out\tcoreaudio,%s\t%s\n", name, name);
		}
		CFRelease(text);
	}
out:
	free(devices);
}
