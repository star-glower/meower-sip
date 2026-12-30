package io.github.starglower.meowersip.core

import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable
data class CallRecord(
    val number: String,
    val name: String?,
    val direction: Direction,
    val outcome: Outcome,
    /** Milliseconds since 1970. */
    val date: Long,
    val seconds: Long = 0,
    val id: String = UUID.randomUUID().toString(),
) {
    enum class Direction { INCOMING, OUTGOING }
    enum class Outcome { ANSWERED, MISSED, DECLINED, UNANSWERED, FAILED }

    companion object {
        const val LIMIT = 200
    }
}

/** 0:07, 12:30, 1:02:05 */
fun durationText(seconds: Long): String {
    val total = seconds.coerceAtLeast(0)
    val rest = "%02d".format(null, total % 60)
    val minutes = total / 60 % 60
    return if (total < 3600) "$minutes:$rest" else "${total / 3600}:${"%02d".format(null, minutes)}:$rest"
}

/** What a call is for. The server features in companion/ say so with a mark before the caller's name. */
enum class CallPurpose {
    ORDINARY,

    /** The caller recorded why they are calling; it is played when the call is answered. */
    SCREENING,

    /** Someone is leaving a voicemail, and answering only listens. */
    LIVE_VOICEMAIL;

    companion object {
        /** Splits the name the server sent into the purpose and the caller's own name. */
        fun read(serverName: String): Pair<CallPurpose, String> {
            for ((mark, purpose) in listOf("[meower-screen]" to SCREENING, "[meower-live]" to LIVE_VOICEMAIL)) {
                if (serverName.startsWith(mark)) return purpose to serverName.removePrefix(mark).trim()
            }
            return ORDINARY to serverName
        }
    }
}

/** Why a call ended without (or during) a conversation, in terms a person understands. */
enum class CallFailure {
    BUSY, DECLINED, NOT_FOUND, UNAVAILABLE, NO_ANSWER, INCOMPATIBLE, FORBIDDEN, SERVER, NETWORK;

    companion object {
        private val networkWords =
            listOf("timed out", "refused", "unreachable", "no route", "reset by peer", "broken pipe")

        /** null means an ordinary hang-up. */
        fun of(code: Int, reason: String): CallFailure? = when (code) {
            486, 600 -> BUSY
            603 -> DECLINED
            404, 484, 604 -> NOT_FOUND
            480, 410 -> UNAVAILABLE
            408 -> NO_ANSWER
            488, 606 -> INCOMPATIBLE
            401, 403, 407 -> FORBIDDEN
            487 -> null
            in 500..599 -> SERVER
            in 300..699 -> UNAVAILABLE
            else -> {
                val text = reason.lowercase()
                // "Connection reset by user" is also how the engine words a normal hang-up.
                if ("connection reset by user" !in text && networkWords.any { it in text }) NETWORK else null
            }
        }
    }
}

/** Why registration did not work, so the app can say what to change. */
enum class RegistrationProblem {
    CREDENTIALS, UNKNOWN_EXTENSION, CERTIFICATE, UNREACHABLE, TIMEOUT, OTHER;

    /** Retrying a wrong password gets the phone's address blocked by fail2ban on FreePBX. */
    val stopsRetrying get() = this == CREDENTIALS || this == UNKNOWN_EXTENSION

    companion object {
        private val unreachableWords = listOf(
            "refused", "unreachable", "no route", "host is down", "not known", "no address",
            "reset by peer", "can't assign", "destination address", "no such",
        )

        fun of(reason: String, transport: Transport): RegistrationProblem {
            val text = reason.lowercase()
            return when (text.takeWhile { it in '0'..'9' }.toIntOrNull()) {
                401, 403, 407 -> CREDENTIALS
                404 -> UNKNOWN_EXTENSION
                408, 503 -> TIMEOUT
                else -> when {
                    "certificate" in text || (transport == Transport.TLS && "protocol error" in text) -> CERTIFICATE
                    "timed out" in text -> TIMEOUT
                    unreachableWords.any { it in text } -> UNREACHABLE
                    else -> OTHER
                }
            }
        }
    }
}

object Redaction {
    private val secretWords =
        listOf("authorization", "authenticate", "password", "auth_pass", "crypto:", "a=crypto")
    private val longNumber = Regex("[0-9]{5,}")

    /** Makes an engine log line safe to share: no credentials, and long numbers keep two digits. */
    fun clean(line: String): String {
        val lower = line.lowercase()
        if (secretWords.any { it in lower }) return "[line with credentials removed]"
        // IP address parts and extensions are short; anything longer may be a phone number.
        return longNumber.replace(line) { "•".repeat(it.value.length - 2) + it.value.takeLast(2) }
    }
}
