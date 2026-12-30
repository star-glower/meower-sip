/*
 * Which microphones and speakers a computer has. Works without a running
 * engine. Phones do not need this: there, the system routes the sound.
 */
#pragma once

#include <stddef.h>

/*
 * Writes one line for each device: "in" or "out", its id for the engine and
 * its name for people, separated by tabs.
 */
void meower_list_devices(char *out, size_t size);
