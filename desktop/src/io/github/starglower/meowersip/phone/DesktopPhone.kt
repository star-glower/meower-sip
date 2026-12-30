package io.github.starglower.meowersip.phone

import io.github.starglower.meowersip.core.CallRecord
import io.github.starglower.meowersip.data.Diagnostics
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.engine.SipEngine
import io.github.starglower.meowersip.engine.SoundDevice
import io.github.starglower.meowersip.system.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DesktopPhone(private val scope: CoroutineScope, private val preferences: Preferences, diagnostics: Diagnostics) : PhonePlatform {
    override val audio = DesktopAudioControl(scope, preferences, diagnostics)

    /** Calls that nobody took, for a note next to the clock. */
    val missed = MutableSharedFlow<ActiveCall>(extraBufferCapacity = 8)

    override fun newEngine() = SipEngine(scope, preferences)
    override fun hasMicrophone() = SoundDevice.all().any { it.isInput }
    override fun showMissed(call: ActiveCall) {
        if (call.direction == CallRecord.Direction.INCOMING) missed.tryEmit(call)
    }
}

/** Ringing, the ringback tone and the choice of devices. */
class DesktopAudioControl(
    private val scope: CoroutineScope, private val preferences: Preferences, private val diagnostics: Diagnostics,
) : CallAudio {
    // A computer has no such buttons.
    override var onAnswer: () -> Unit = {}
    override var onEnd: () -> Unit = {}
    override var onHold: (Boolean) -> Unit = {}
    override var onMute: (Boolean) -> Unit = {}

    private val _routes = MutableStateFlow(CallAudio.Routes(canChange = false))
    override val routes: StateFlow<CallAudio.Routes> = _routes.asStateFlow()
    private var tone: Tone? = null
    private var isRingback = false

    init {
        scope.launch {
            preferences.state.map { it.microphone to it.speaker }.distinctUntilChanged().drop(1).collect {
                withContext(Dispatchers.IO) { SipEngine.useDevices(preferences.now) }
                readRoutes()
            }
        }
    }

    override fun begin(call: ActiveCall) {
        if (call.direction == CallRecord.Direction.INCOMING) play(Tone.ring)
        scope.launch {
            // The headset may have been plugged in or pulled out since the last call.
            withContext(Dispatchers.IO) { SipEngine.useDevices(preferences.now) }
            readRoutes()
        }
    }

    private suspend fun readRoutes() {
        val speakers = withContext(Dispatchers.IO) { SoundDevice.all().filterNot { it.isInput } }
        val all = listOf(AudioRoute(AudioRoute.Kind.DEVICE, "", "")) + speakers.map { AudioRoute(AudioRoute.Kind.DEVICE, it.name, it.id) }
        _routes.value = CallAudio.Routes(all.firstOrNull { it.key == preferences.now.speaker } ?: all.first(), all, canChange = speakers.size > 1)
    }

    override fun answered() = stopTone()
    override fun connected() {}
    override fun setHeld(held: Boolean) {}
    override fun setMuted(muted: Boolean) {}
    override fun end(byUser: Boolean, wasRinging: Boolean) = stopTone()
    override fun toggleSpeaker() {}
    override fun use(route: AudioRoute) = preferences.change { it.copy(speaker = route.key) }

    override fun startRingback() {
        if (isRingback) return
        play(Tone.ringback)
        isRingback = true
    }

    override fun stopRingback() {
        if (isRingback) stopTone()
    }

    private fun play(sound: ShortArray) {
        stopTone()
        tone = Tone(sound) { diagnostics.add("sound: $it") }
    }

    private fun stopTone() {
        tone?.stop()
        tone = null
        isRingback = false
    }
}

/** Keeps the connection healthy: a laptop sleeps, and a network comes back later than the app. */
class RegistrationWatch(scope: CoroutineScope, private val store: Store, private val phone: PhoneController) {
    init {
        scope.launch {
            var last = System.currentTimeMillis()
            var quiet = 0
            while (true) {
                delay(TICK)
                val now = System.currentTimeMillis()
                val slept = now - last > TICK * 3
                last = now
                if (store.now.account == null || store.now.isDemo) continue
                if (slept) phone.networkChanged()
                quiet = if (phone.status.value is Status.Failed) quiet + 1 else 0
                if (quiet >= 4) {
                    quiet = 0
                    phone.connectIfNeeded()
                }
            }
        }
    }

    private companion object {
        const val TICK = 15_000L
    }
}
