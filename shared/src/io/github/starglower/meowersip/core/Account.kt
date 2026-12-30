package io.github.starglower.meowersip.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Transport {
    @SerialName("tls") TLS,
    @SerialName("tcp") TCP,
    @SerialName("udp") UDP;

    val id get() = name.lowercase()
    val defaultPort get() = if (this == TLS) 5061 else 5060
}

/** One FreePBX extension. The password is not part of it; see [io.github.starglower.meowersip.data.Secrets]. */
@Serializable
data class SipAccount(
    val server: String = "",
    val port: Int? = null,
    val username: String = "",
    val authUsername: String = "",
    val transport: Transport = Transport.TLS,
    val requireEncryptedAudio: Boolean = false,
    val verifyCertificate: Boolean = true,
    val voicemailNumber: String = "*97",
) {
    /** For the engine: 0 off, 1 when possible, 2 required. Keys travel inside the signalling, so without TLS it is off. */
    val audioEncryption
        get() = when {
            transport != Transport.TLS -> 0
            requireEncryptedAudio -> 2
            else -> 1
        }

    companion object {
        /** Accepts what people paste: "sip:pbx.example.org:5061", "https://pbx/admin", " 10.0.0.2 ". */
        fun parseServer(input: String): Pair<String, Int?>? {
            var text = input.trim()
            listOf("sips:", "sip:", "https://", "http://").firstOrNull { text.startsWith(it, ignoreCase = true) }
                ?.let { text = text.drop(it.length) }
            text = text.takeWhile { it !in "/;?" }.substringAfterLast('@')

            var port: Int? = null
            if (text.startsWith("[")) {
                // [2001:db8::1]:5061
                val close = text.indexOf(']')
                if (close < 0) return null
                val rest = text.substring(close + 1)
                if (rest.startsWith(":")) port = validPort(rest.drop(1)) ?: return null
                else if (rest.isNotEmpty()) return null
                text = text.substring(1, close)
            } else if (text.count { it == ':' } == 1) {
                port = validPort(text.substringAfter(':')) ?: return null
                text = text.substringBefore(':')
            }

            val valid = if (':' in text) text.all { it in "0123456789abcdefABCDEF:." }
            else text.all { it.isLetterOrDigit() || it in "-._" }
            return if (text.isNotEmpty() && text.length < 254 && valid) text to port else null
        }

        fun validPort(text: String): Int? = text.toIntOrNull()?.takeIf { it in 1..65535 }

        fun isValidUsername(name: String) =
            name.length in 1..63 && name.all { it.isAsciiLetterOrDigit() || it in "._+-*#" }
    }
}

internal fun Char.isAsciiLetterOrDigit() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
