package io.github.starglower.meowersip.phone

import kotlinx.coroutines.flow.StateFlow

/** Somewhere the call can be heard. */
data class AudioRoute(val kind: Kind, val name: String, val key: String) {
    /** DEVICE is anything on a computer, known only by its name. */
    enum class Kind { PHONE, HEADSET, BLUETOOTH, SPEAKER, DEVICE }
}

/**
 * Everything heard besides the voices, which the engine takes care of: ringing, the ringback tone,
 * and where sound goes. Also what headset buttons and the like ask for.
 */
interface CallAudio {
    /** [canChange] is off on a computer with a single speaker. */
    data class Routes(val current: AudioRoute? = null, val available: List<AudioRoute> = emptyList(), val canChange: Boolean = true) {
        val isSpeaker get() = current?.kind == AudioRoute.Kind.SPEAKER

        /** With only a speaker to switch on and off, a button does. */
        val needsList get() = available.any { it.kind == AudioRoute.Kind.BLUETOOTH || it.kind == AudioRoute.Kind.DEVICE }
    }

    var onAnswer: () -> Unit
    var onEnd: () -> Unit
    var onHold: (Boolean) -> Unit
    var onMute: (Boolean) -> Unit
    val routes: StateFlow<Routes>

    /** An outgoing call is being made, or an incoming one rings. */
    fun begin(call: ActiveCall)

    /** The person picked up. */
    fun answered()

    /** The other side picked up. */
    fun connected()
    fun setHeld(held: Boolean)
    fun setMuted(muted: Boolean)
    fun end(byUser: Boolean, wasRinging: Boolean)
    fun toggleSpeaker()
    fun use(route: AudioRoute)
    fun startRingback()
    fun stopRingback()
}
