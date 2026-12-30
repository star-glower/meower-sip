package io.github.starglower.meowersip.phone

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telecom.DisconnectCause
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import androidx.core.telecom.CallsManager
import io.github.starglower.meowersip.core.CallRecord
import io.github.starglower.meowersip.data.Diagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Somewhere the call can be heard. */
data class AudioRoute(val kind: Kind, val name: String, val key: String) {
    enum class Kind { PHONE, HEADSET, BLUETOOTH, SPEAKER }
}

/**
 * Tells Android about the call, so that headset buttons, cars and mobile calls work with it, and
 * takes care of everything heard besides the voices: ringing, the ringback tone and where sound goes.
 */
class CallAudio(
    private val context: Context,
    private val scope: CoroutineScope,
    private val diagnostics: Diagnostics,
) {
    data class Routes(val current: AudioRoute? = null, val available: List<AudioRoute> = emptyList()) {
        val isSpeaker get() = current?.kind == AudioRoute.Kind.SPEAKER
    }

    /** From a headset, a car or a watch. */
    var onAnswer: () -> Unit = {}
    var onEnd: () -> Unit = {}
    var onHold: (Boolean) -> Unit = {}
    var onMute: (Boolean) -> Unit = {}

    private val _routes = MutableStateFlow(Routes())
    val routes: StateFlow<Routes> = _routes.asStateFlow()

    private val audio = context.getSystemService(AudioManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "meower:call").once()
    private val near = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "meower:ear").once()
    private val calls = CallsManager(context).takeIf {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELECOM) && runCatching {
            it.registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE)
        }.isSuccess
    }

    /** The call as Android knows it; null when it would not take it, and the app does the audio itself. */
    private var system: Job? = null
    private var control: CallControlScope? = null
    private var endpoints = emptyMap<String, CallEndpointCompat>()
    private var isOwnAudio = false
    private var isIncoming = false
    private var isActive = false

    private val ringer = Ringer(context, audio)
    private var ringback: ToneGenerator? = null

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        ).build()
    private val deviceListener = AudioManager.OnCommunicationDeviceChangedListener { readOwnRoutes() }

    private fun PowerManager.WakeLock.once() = apply { setReferenceCounted(false) }

    /** An outgoing call is being made, or an incoming one rings. */
    fun begin(call: ActiveCall) {
        isIncoming = call.direction == CallRecord.Direction.INCOMING
        isActive = false
        awake.acquire(12 * 3_600_000L)
        if (isIncoming) ringer.start() else follow()
        val manager = calls
        if (manager == null) {
            if (!isIncoming) startOwnAudio()
            return
        }
        system = scope.launch {
            try {
                manager.addCall(
                    CallAttributesCompat(
                        call.title,
                        Uri.fromParts("sip", call.number.ifEmpty { "unknown" }, null),
                        if (isIncoming) CallAttributesCompat.DIRECTION_INCOMING else CallAttributesCompat.DIRECTION_OUTGOING,
                        CallAttributesCompat.CALL_TYPE_AUDIO_CALL,
                        CallAttributesCompat.SUPPORTS_SET_INACTIVE,
                    ),
                    onAnswer = { onAnswer() },
                    onDisconnect = { onEnd() },
                    onSetActive = { onHold(false) },
                    onSetInactive = { onHold(true) },
                ) {
                    control = this
                    launch {
                        currentCallEndpoint.collect { endpoint ->
                            _routes.update { it.copy(current = route(endpoint)) }
                            follow()
                        }
                    }
                    launch {
                        availableEndpoints.collect { all ->
                            endpoints = all.associateBy { it.identifier.toString() }
                            _routes.update { it.copy(available = all.map(::route)) }
                        }
                    }
                    launch { isMuted.drop(1).collect { onMute(it) } }
                    // The person may have been quicker than Android.
                    if (isActive) launch { activate(this@addCall) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                diagnostics.add("Android would not take the call: ${error.javaClass.simpleName} ${error.message}")
                if (awake.isHeld && (!isIncoming || isActive)) startOwnAudio()
            } finally {
                control = null
            }
        }
    }

    /** The person picked up. */
    fun answered() {
        ringer.stop()
        isActive = true
        follow()
        val control = control
        if (control != null) scope.launch { activate(control) }
        else if (system?.isActive != true) startOwnAudio()
    }

    /** The other side picked up. */
    fun connected() {
        isActive = true
        control?.let { scope.launch { activate(it) } }
    }

    private suspend fun activate(control: CallControlScope) {
        if (isIncoming) control.answer(CallAttributesCompat.CALL_TYPE_AUDIO_CALL) else control.setActive()
    }

    fun setHeld(held: Boolean) {
        val control = control ?: return
        scope.launch { if (held) control.setInactive() else control.setActive() }
    }

    /** Opening the mic also has to undo a mute that came from a headset or the system. */
    fun setMuted(muted: Boolean) {
        if (!muted && audio.isMicrophoneMute) audio.isMicrophoneMute = false
    }

    fun end(byUser: Boolean, wasRinging: Boolean) {
        ringer.stop()
        stopRingback()
        if (near.isHeld) near.release()
        control?.let { control ->
            val cause = when {
                wasRinging && byUser -> DisconnectCause.REJECTED
                wasRinging -> DisconnectCause.MISSED
                byUser -> DisconnectCause.LOCAL
                else -> DisconnectCause.REMOTE
            }
            scope.launch { control.disconnect(DisconnectCause(cause)) }
        } ?: system?.cancel()
        system = null
        stopOwnAudio()
        _routes.value = Routes()
        if (awake.isHeld) awake.release()
    }

    // Where the sound goes

    fun toggleSpeaker() {
        val routes = _routes.value
        val target = if (routes.isSpeaker) {
            routes.available.firstOrNull { it.kind == AudioRoute.Kind.BLUETOOTH }
                ?: routes.available.firstOrNull { it.kind == AudioRoute.Kind.HEADSET }
                ?: routes.available.firstOrNull { it.kind == AudioRoute.Kind.PHONE }
        } else {
            routes.available.firstOrNull { it.kind == AudioRoute.Kind.SPEAKER }
        }
        target?.let(::use)
    }

    fun use(route: AudioRoute) {
        val endpoint = endpoints[route.key]
        val control = control
        if (control != null && endpoint != null) {
            scope.launch { control.requestEndpointChange(endpoint) }
        } else if (isOwnAudio) {
            audio.availableCommunicationDevices.firstOrNull { it.id.toString() == route.key }
                ?.let(audio::setCommunicationDevice)
        }
    }

    private fun route(endpoint: CallEndpointCompat) = AudioRoute(
        when (endpoint.type) {
            CallEndpointCompat.TYPE_SPEAKER -> AudioRoute.Kind.SPEAKER
            CallEndpointCompat.TYPE_WIRED_HEADSET -> AudioRoute.Kind.HEADSET
            CallEndpointCompat.TYPE_BLUETOOTH, CallEndpointCompat.TYPE_STREAMING -> AudioRoute.Kind.BLUETOOTH
            else -> AudioRoute.Kind.PHONE
        },
        endpoint.name.toString(), endpoint.identifier.toString(),
    )

    private fun route(device: AudioDeviceInfo) = AudioRoute(
        when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.Kind.SPEAKER
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute.Kind.PHONE
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID -> AudioRoute.Kind.BLUETOOTH
            else -> AudioRoute.Kind.HEADSET
        },
        device.productName.toString(), device.id.toString(),
    )

    /** Turns the screen off when the phone is at your ear. */
    private fun follow() {
        val atEar = (isActive || !isIncoming) && (_routes.value.current?.kind ?: AudioRoute.Kind.PHONE) == AudioRoute.Kind.PHONE
        if (atEar == near.isHeld) return
        if (atEar) near.acquire(12 * 3_600_000L) else near.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }

    private fun startOwnAudio() {
        if (isOwnAudio) return
        isOwnAudio = true
        audio.requestAudioFocus(focus)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        audio.addOnCommunicationDeviceChangedListener(context.mainExecutor, deviceListener)
        readOwnRoutes()
    }

    private fun stopOwnAudio() {
        if (!isOwnAudio) return
        isOwnAudio = false
        audio.removeOnCommunicationDeviceChangedListener(deviceListener)
        audio.clearCommunicationDevice()
        audio.mode = AudioManager.MODE_NORMAL
        audio.abandonAudioFocusRequest(focus)
    }

    private fun readOwnRoutes() {
        _routes.value = Routes(audio.communicationDevice?.let(::route), audio.availableCommunicationDevices.map(::route))
        follow()
    }

    // Tones

    fun startRingback() {
        if (ringback != null) return
        ringback = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60) }.getOrNull()
        ringback?.startTone(ToneGenerator.TONE_SUP_RINGTONE)
    }

    fun stopRingback() {
        ringback?.stopTone()
        ringback?.release()
        ringback = null
    }
}

/** The person's own ringtone and vibration, obeying silent and vibrate mode. */
private class Ringer(private val context: Context, private val audio: AudioManager) {
    private var tone: Ringtone? = null
    private val vibrator: Vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private var isVibrating = false

    fun start() {
        stop()
        val isTalking = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
        if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        if (vibrator.hasVibrator()) {
            isVibrating = true
            vibrator.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 900, 1100), 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE),
            )
        }
        if (isTalking || audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        tone = runCatching {
            RingtoneManager.getRingtone(context, RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE))
        }.getOrNull()?.apply {
            audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            isLooping = true
            play()
        }
    }

    fun stop() {
        tone?.stop()
        tone = null
        if (isVibrating) vibrator.cancel()
        isVibrating = false
    }
}
