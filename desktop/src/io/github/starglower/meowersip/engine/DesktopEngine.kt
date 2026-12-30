package io.github.starglower.meowersip.engine

import io.github.starglower.meowersip.core.SipAccount
import io.github.starglower.meowersip.system.Device
import io.github.starglower.meowersip.system.Preferences
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Suppress("UnsafeDynamicallyLoadedCode") // It is ours, and lies next to the app.
internal fun loadEngineLibrary() = System.load(Device.bundled(System.mapLibraryName("meowersip")).absolutePath)

/** engine/jni/desktop.c: what the shared [NativeEngine] does not need on a phone. */
internal object DesktopAudio {
    init {
        // Loads the library, and tells it where events go.
        NativeEngine
    }

    @JvmStatic external fun devices(): ByteArray
    @JvmStatic external fun use(source: ByteArray, player: ByteArray)
    @JvmStatic external fun protect(bytes: ByteArray, open: Boolean): ByteArray?
    @JvmStatic external fun colorTitleBar(window: Long, dark: Boolean, color: Int)
}

/** A microphone or a speaker. The id is what the engine calls it. */
data class SoundDevice(val isInput: Boolean, val id: String, val name: String) {
    companion object {
        /** Asks the system each time, because headsets come and go. */
        fun all(): List<SoundDevice> = runCatching {
            DesktopAudio.devices().decodeToString().lines().mapNotNull { line ->
                val (kind, id, name) = line.split('\t').takeIf { it.size == 3 } ?: return@mapNotNull null
                SoundDevice(kind == "in", id, name)
            }
        }.getOrDefault(emptyList())
    }
}

/** Kotlin face of engine/bridge. */
class SipEngine(private val scope: CoroutineScope, private val preferences: Preferences) : PhoneEngine {
    override var onEvent: ((EngineEvent) -> Unit)? = null

    override suspend fun start(account: SipAccount, password: String): Boolean = withContext(queue) {
        NativeEngine.stop()
        NativeEngine.receiver = { event -> scope.launch { onEvent?.invoke(event) } }
        val isStarted = NativeEngine.start(
            account.server.encodeToByteArray(), account.port ?: 0, account.username.encodeToByteArray(),
            account.authUsername.encodeToByteArray(), password.encodeToByteArray(),
            account.transport.id.encodeToByteArray(), account.audioEncryption, account.verifyCertificate,
            Device.bundled("cacert.pem").path.encodeToByteArray(),
        ) == 0
        if (isStarted) useDevices(preferences.now)
        isStarted
    }

    override suspend fun stop() = withContext(queue) { NativeEngine.stop() }

    override fun dial(number: String) = NativeEngine.dial(number.encodeToByteArray()).takeIf { it > 0 }
    override fun answer(call: Int) = NativeEngine.answer(call)
    override fun hangUp(call: Int) = NativeEngine.hangUp(call)
    override fun setHold(call: Int, hold: Boolean) = NativeEngine.hold(call, hold)
    override fun setMute(call: Int, mute: Boolean) = NativeEngine.mute(call, mute)
    override fun sendDigit(call: Int, digit: Char) = NativeEngine.digit(call, digit.code)
    override fun transfer(call: Int, number: String) = NativeEngine.transfer(call, number.encodeToByteArray())
    override fun consult(call: Int, number: String) =
        NativeEngine.consult(call, number.encodeToByteArray()).takeIf { it > 0 }
    override fun completeTransfer(call: Int) = NativeEngine.completeTransfer(call)
    override fun watch(numbers: List<String>) = NativeEngine.watch(numbers.joinToString(" ").encodeToByteArray())
    override fun reconnect() = NativeEngine.reconnect()
    override fun wake() = NativeEngine.wake()

    companion object {
        /** Starting and stopping block for a moment, and must not overlap, even between instances. */
        private val queue = Executors.newSingleThreadExecutor { Thread(it, "meower-control").apply { isDaemon = true } }
            .asCoroutineDispatcher()

        /** A chosen headset that is not plugged in must not leave a call silent. */
        fun useDevices(wanted: Preferences.State) {
            val there = SoundDevice.all().map { it.id }.toSet()
            fun usable(id: String) = id.takeIf { it in there }.orEmpty().encodeToByteArray()
            DesktopAudio.use(usable(wanted.microphone), usable(wanted.speaker))
        }

        /** For the end of the program: signs out, so that the server stops ringing here. */
        fun shutDown() = NativeEngine.stop()
    }
}
