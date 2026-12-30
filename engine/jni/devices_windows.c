/* Windows: what the sound settings list as active. See devices.h. */
#define CINTERFACE
#define COBJMACROS
#include <initguid.h>
#include <windows.h>
#include <mmdeviceapi.h>
#include <functiondiscoverykeys_devpkey.h>
#include <stdio.h>
#include <string.h>

#include "devices.h"

static void add_device(IMMDevice *device, const char *kind, char *out,
		       size_t size)
{
	LPWSTR wide_id = NULL;
	IPropertyStore *store = NULL;
	PROPVARIANT value;
	char id[256] = "", name[256] = "";
	size_t used = strlen(out);

	PropVariantInit(&value);
	if (SUCCEEDED(IMMDevice_GetId(device, &wide_id)))
		WideCharToMultiByte(CP_UTF8, 0, wide_id, -1, id, sizeof(id),
				    NULL, NULL);
	if (SUCCEEDED(IMMDevice_OpenPropertyStore(device, STGM_READ, &store))) {
		if (SUCCEEDED(IPropertyStore_GetValue(
			    store, &PKEY_Device_FriendlyName, &value)) &&
		    value.vt == VT_LPWSTR)
			WideCharToMultiByte(CP_UTF8, 0, value.pwszVal, -1, name,
					    sizeof(name), NULL, NULL);
		PropVariantClear(&value);
		IPropertyStore_Release(store);
	}
	CoTaskMemFree(wide_id);
	if (id[0])
		snprintf(out + used, size - used, "%s\twasapi,%s\t%s\n", kind,
			 id, name[0] ? name : id);
}

static void add_all(IMMDeviceEnumerator *all, EDataFlow flow, const char *kind,
		    char *out, size_t size)
{
	IMMDeviceCollection *devices = NULL;
	UINT count = 0;

	if (FAILED(IMMDeviceEnumerator_EnumAudioEndpoints(
		    all, flow, DEVICE_STATE_ACTIVE, &devices)))
		return;
	(void)IMMDeviceCollection_GetCount(devices, &count);
	for (UINT i = 0; i < count; i++) {
		IMMDevice *device = NULL;

		if (FAILED(IMMDeviceCollection_Item(devices, i, &device)))
			continue;
		add_device(device, kind, out, size);
		IMMDevice_Release(device);
	}
	IMMDeviceCollection_Release(devices);
}

void meower_list_devices(char *out, size_t size)
{
	/* Fails when Java has set this thread up differently, which also works. */
	HRESULT initialized = CoInitializeEx(NULL, COINIT_MULTITHREADED);
	IMMDeviceEnumerator *all = NULL;

	out[0] = '\0';
	if (SUCCEEDED(CoCreateInstance(&CLSID_MMDeviceEnumerator, NULL,
				       CLSCTX_ALL, &IID_IMMDeviceEnumerator,
				       (void **)&all))) {
		add_all(all, eCapture, "in", out, size);
		add_all(all, eRender, "out", out, size);
		IMMDeviceEnumerator_Release(all);
	}
	if (SUCCEEDED(initialized))
		CoUninitialize();
}
