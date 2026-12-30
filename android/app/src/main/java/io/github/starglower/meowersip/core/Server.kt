package io.github.starglower.meowersip.core

import java.net.URI
import kotlinx.serialization.Serializable

/** Where the Meower scripts are. */
object ScriptAddress {
    /** "pbx.example.org" becomes "https://pbx.example.org/meower/meower-directory.php". */
    fun directory(input: String): URI? = parse(input, "/meower/meower-directory.php")

    /** Takes a server name or the address of either script. */
    fun voicemail(input: String): URI? = parse(input, "/meower/meower-voicemail.php")?.let {
        if (it.path.endsWith("/meower-directory.php")) {
            URI(it.toString().replace("/meower-directory.php", "/meower-voicemail.php"))
        } else it
    }

    private fun parse(input: String, defaultPath: String): URI? {
        var text = input.trim()
        if (text.isEmpty()) return null
        if ("://" !in text) text = "https://$text"
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (uri.host.isNullOrEmpty() || uri.rawUserInfo != null) return null
        if (scheme != "https" && !(scheme == "http" && isLocal(uri.host))) return null
        return if (uri.path.isNullOrEmpty() || uri.path == "/") uri.resolve(defaultPath) else uri
    }

    /** Without encryption the access key may only travel inside your own network. */
    fun isLocal(host: String): Boolean {
        val name = host.trim('[', ']').lowercase()
        if (name == "::1" || name.startsWith("fe80:") || (':' in name && (name.startsWith("fc") || name.startsWith("fd")))) return true
        val numbers = name.split('.').map { it.toIntOrNull() ?: return name.endsWith(".local") || '.' !in name && ':' !in name }
        if (numbers.size != 4) return false
        val (a, b) = numbers
        return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 169 && b == 254)
    }
}

/** One message in the mailbox, as written by companion/meower-voicemail.php. */
@Serializable
data class VoicemailMessage(
    val id: String,
    /** "INBOX" until heard, then "Old". */
    val folder: String,
    val from: String,
    val name: String? = null,
    /** Seconds since 1970. */
    val date: Double,
    val seconds: Long,
) {
    val isNew get() = folder == "INBOX"
}

@Serializable
data class VoicemailPayload(val version: Int, val messages: List<VoicemailMessage>)

object Waveform {
    /**
     * The loudness of a recording in "count" slices, each 0...1, for drawing it.
     * Empty when the file is not 16-bit PCM.
     */
    fun peaks(wav: ByteArray, count: Int): List<Float> {
        fun tag(at: Int) = String(wav, at, 4, Charsets.ISO_8859_1)
        fun number(at: Int, length: Int) = (0 until length).sumOf { (wav[at + it].toLong() and 0xFF) shl (8 * it) }
        if (count <= 0 || wav.size <= 12 || tag(0) != "RIFF" || tag(8) != "WAVE") return emptyList()

        var offset = 12L
        var isPcm16 = false
        while (offset + 8 <= wav.size) {
            val at = offset.toInt()
            val size = number(at + 4, 4)
            val start = at + 8
            if (tag(at) == "fmt " && start + 16 <= wav.size) {
                isPcm16 = number(start, 2) == 1L && number(start + 14, 2) == 16L
            } else if (tag(at) == "data") {
                val samples = ((minOf(start + size, wav.size.toLong()) - start) / 2).toInt()
                if (!isPcm16 || samples <= 0) return emptyList()
                val peaks = IntArray(count)
                for (index in 0 until samples) {
                    val value = kotlin.math.abs(number(start + index * 2, 2).toShort().toInt())
                    val slice = (index.toLong() * count / samples).toInt()
                    if (value > peaks[slice]) peaks[slice] = value
                }
                // A floor, so that a silent message does not look like shouting.
                val top = maxOf(peaks.max(), 2000).toFloat()
                return peaks.map { it / top }
            }
            offset = start + size + size % 2
        }
        return emptyList()
    }
}

/** Licence files are wrapped for wide screens. This joins their lines back into paragraphs. */
fun reflowLicense(text: String): String {
    val listItem = Regex("^(-|[0-9]{1,2}\\.|\\([a-z0-9]\\)) .*")
    val paragraphs = mutableListOf<String>()
    var current = ""
    for (line in text.lines().map(String::trim)) {
        // A blank line or the start of a list item ends the paragraph.
        if (line.isEmpty() || listItem.matches(line)) {
            if (current.isNotEmpty()) paragraphs += current
            current = line
        } else {
            current += if (current.isEmpty()) line else " $line"
        }
    }
    if (current.isNotEmpty()) paragraphs += current
    return paragraphs.joinToString("\n\n")
}
