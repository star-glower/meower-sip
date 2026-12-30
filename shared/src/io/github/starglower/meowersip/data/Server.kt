package io.github.starglower.meowersip.data

import io.github.starglower.meowersip.core.DirectoryPayload
import io.github.starglower.meowersip.core.ScriptAddress
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** What can go wrong when asking one of the Meower scripts on the phone system. */
enum class ServerProblem { ADDRESS, TOKEN, NOT_FOUND, CERTIFICATE, UNREACHABLE, RESPONSE }

class ServerException(val problem: ServerProblem) : Exception(problem.name)

object Server {
    val json = Json { ignoreUnknownKeys = true }
    private const val LIMIT = 30_000_000

    /** GET, or POST when there is a form. */
    suspend fun send(address: URI, token: String, form: String? = null): ByteArray = withContext(Dispatchers.IO) {
        try {
            val connection = address.toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.useCaches = false
                // A redirect would carry the token to wherever the server points.
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("X-Meower-Token", token)
                if (form != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    connection.outputStream.use { it.write(form.encodeToByteArray()) }
                }
                when (connection.responseCode) {
                    200 -> {}
                    401, 403 -> throw ServerException(ServerProblem.TOKEN)
                    404 -> throw ServerException(ServerProblem.NOT_FOUND)
                    else -> throw ServerException(ServerProblem.RESPONSE)
                }
                connection.inputStream.use { input ->
                    input.readNBytes(LIMIT + 1).also { if (it.size > LIMIT) throw ServerException(ServerProblem.RESPONSE) }
                }
            } finally {
                connection.disconnect()
            }
        } catch (_: SSLException) {
            throw ServerException(ServerProblem.CERTIFICATE)
        } catch (_: IOException) {
            throw ServerException(ServerProblem.UNREACHABLE)
        } catch (_: IllegalArgumentException) {
            // For example a key with a line break in it, which no header can carry.
            throw ServerException(ServerProblem.TOKEN)
        }
    }
}

/** Reads the extension list from companion/meower-directory.php on the phone system. */
class DirectorySync(private val store: Store, private val diagnostics: Diagnostics) {
    /** Returns null on success. Without an address there is nothing to do. */
    suspend fun sync(): ServerProblem? {
        val state = store.now
        val token = store.directoryToken
        if (state.isDemo || state.settings.directoryAddress.isEmpty() || token == null) return null
        return try {
            val address = ScriptAddress.directory(state.settings.directoryAddress)
                ?: throw ServerException(ServerProblem.ADDRESS)
            val payload = runCatching {
                Server.json.decodeFromString<DirectoryPayload>(Server.send(address, token).decodeToString())
            }.getOrElse { throw it as? ServerException ?: ServerException(ServerProblem.RESPONSE) }
            if (payload.version != 1) throw ServerException(ServerProblem.RESPONSE)
            // The account may have been removed or changed while waiting.
            if (store.now.settings.directoryAddress == state.settings.directoryAddress && !store.now.isDemo) {
                store.apply(payload.users)
            }
            null
        } catch (error: ServerException) {
            diagnostics.add("directory: ${error.problem}")
            error.problem
        }
    }

    suspend fun syncIfOld() {
        val last = store.now.settings.lastSync
        if (last == null || System.currentTimeMillis() - last > 3_600_000) sync()
    }
}
