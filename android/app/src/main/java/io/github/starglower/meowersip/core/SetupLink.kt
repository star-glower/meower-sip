package io.github.starglower.meowersip.core

import java.net.URLDecoder

/**
 * The code shown by "Set up phone" on the FreePBX page:
 * meower://setup?v=1&server=…&port=…&transport=…&extension=…&secret=…&directory=…&voicemail=…
 * It only fills in the form. Nothing connects before the person says so.
 */
data class SetupLink(
    val account: SipAccount,
    val password: String,
    /** Access keys for the server scripts, present when those features are switched on. */
    val directoryKey: String?,
    val voicemailKey: String?,
) {
    // Never print the password, for example in a crash report.
    override fun toString() = "SetupLink"

    companion object {
        private const val START = "meower://setup?"

        fun parse(input: String): SetupLink? {
            val text = input.trim()
            if (text.length >= 2000 || !text.startsWith(START, ignoreCase = true)) return null
            val fields = mutableMapOf<String, String>()
            for (part in text.drop(START.length).substringBefore('#').split('&')) {
                fields.putIfAbsent(part.substringBefore('='), decode(part.substringAfter('=', "")) ?: return null)
            }

            if (fields["v"] != "1") return null
            val (server, serverPort) = fields["server"]?.let(SipAccount::parseServer) ?: return null
            val username = fields["extension"]?.takeIf(SipAccount::isValidUsername) ?: return null
            val secret = fields["secret"]?.takeIf { it.length in 1..255 } ?: return null
            val transport = Transport.entries.find { it.id == (fields["transport"] ?: "tls") } ?: return null
            val port = fields["port"]?.let { SipAccount.validPort(it) ?: return null } ?: serverPort

            return SetupLink(
                // The usual port is left out, so the form looks as if typed by hand.
                SipAccount(server, port.takeIf { it != transport.defaultPort }, username, transport = transport),
                secret,
                fields["directory"]?.takeIf(::isKey),
                fields["voicemail"]?.takeIf(::isKey),
            )
        }

        /** A "+" stands for itself here; URLDecoder would make it a space. */
        private fun decode(text: String): String? =
            runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrNull()

        private fun isKey(text: String) = text.length in 16..128 && text.all(Char::isAsciiLetterOrDigit)
    }
}
