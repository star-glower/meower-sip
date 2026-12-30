package io.github.starglower.meowersip.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.core.SipAccount
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** engine/android/jni.c. The engine runs its own thread, on which [onEvent] is called. */
internal object NativeEngine {
    init {
        System.loadLibrary("meowersip")
    }

    @Volatile var receiver: ((EngineEvent) -> Unit)? = null

    @JvmStatic external fun start(
        server: ByteArray, port: Int, user: ByteArray, authUser: ByteArray, password: ByteArray,
        transport: ByteArray, srtp: Int, verify: Boolean, caFile: ByteArray,
    ): Int
    @JvmStatic external fun stop()
    @JvmStatic external fun dial(number: ByteArray): Int
    @JvmStatic external fun answer(call: Int)
    @JvmStatic external fun hangUp(call: Int)
    @JvmStatic external fun hold(call: Int, hold: Boolean)
    @JvmStatic external fun mute(call: Int, mute: Boolean)
    @JvmStatic external fun digit(call: Int, digit: Int)
    @JvmStatic external fun transfer(call: Int, number: ByteArray)
    @JvmStatic external fun consult(call: Int, number: ByteArray): Int
    @JvmStatic external fun completeTransfer(call: Int)
    @JvmStatic external fun watch(numbers: ByteArray)
    @JvmStatic external fun reconnect()
    @JvmStatic external fun wake()

    /** "type" is enum meower_event_type in meower_engine.h. */
    @JvmStatic
    fun onEvent(type: Int, call: Int, code: Int, count: Int, text: ByteArray, user: ByteArray, name: ByteArray) {
        val event = when (type) {
            0 -> EngineEvent.Registering
            1 -> EngineEvent.Registered
            2 -> EngineEvent.RegistrationFailed(text.decodeToString())
            3 -> EngineEvent.Incoming(call, user.decodeToString(), name.decodeToString())
            4 -> EngineEvent.Ringing(call)
            5 -> EngineEvent.EarlyMedia(call)
            6 -> EngineEvent.Connected(call)
            7 -> EngineEvent.Closed(call, code, text.decodeToString())
            8 -> EngineEvent.TransferFailed(call)
            10 -> EngineEvent.Secured(call)
            12 -> EngineEvent.Voicemail(count)
            11, 13 -> EngineEvent.Log(text.decodeToString())
            // enum meower_line, where 0 is unknown
            14 -> EngineEvent.Line(user.decodeToString(), LineState.entries.getOrNull(count - 1))
            else -> return
        }
        receiver?.invoke(event)
    }
}

/** Kotlin face of engine/bridge. */
class SipEngine(private val context: Context) : PhoneEngine {
    override var onEvent: ((EngineEvent) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val awake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "meower:incoming").apply { setReferenceCounted(false) }

    override suspend fun start(account: SipAccount, password: String): Boolean = withContext(queue) {
        NativeEngine.stop()
        NativeEngine.receiver = { event ->
            // The device may be asleep but for the network packet that brought this.
            if (event is EngineEvent.Incoming) awake.acquire(15_000)
            main.post { onEvent?.invoke(event) }
        }
        NativeEngine.start(
            account.server.encodeToByteArray(), account.port ?: 0, account.username.encodeToByteArray(),
            account.authUsername.encodeToByteArray(), password.encodeToByteArray(),
            account.transport.id.encodeToByteArray(), account.audioEncryption, account.verifyCertificate,
            certificates().path.encodeToByteArray(),
        ) == 0
    }

    override suspend fun stop() = withContext(queue) { NativeEngine.stop() }

    /** The engine reads a file, so the trusted certificates are unpacked once for each app version. */
    private fun certificates(): File {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val file = File(context.noBackupFilesDir, "cacert-${info.lastUpdateTime}.pem")
        if (!file.exists()) {
            context.noBackupFilesDir.listFiles { old -> old.name.startsWith("cacert-") }?.forEach(File::delete)
            val part = File(context.noBackupFilesDir, "cacert.part")
            context.assets.open("cacert.pem").use { input -> part.outputStream().use(input::copyTo) }
            part.renameTo(file)
        }
        return file
    }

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

    private companion object {
        /** Starting and stopping block for a moment, and must not overlap, even between instances. */
        val queue = Executors.newSingleThreadExecutor { Thread(it, "meower-control").apply { isDaemon = true } }
            .asCoroutineDispatcher()
    }
}
