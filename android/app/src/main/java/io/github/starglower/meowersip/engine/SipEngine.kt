package io.github.starglower.meowersip.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import io.github.starglower.meowersip.core.SipAccount
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

internal fun loadEngineLibrary() = System.loadLibrary("meowersip")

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
