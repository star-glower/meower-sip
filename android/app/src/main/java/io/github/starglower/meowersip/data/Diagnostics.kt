package io.github.starglower.meowersip.data

import android.os.Build
import io.github.starglower.meowersip.BuildConfig
import io.github.starglower.meowersip.core.Redaction
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The last few hundred engine messages, with credentials and long numbers removed. */
class Diagnostics {
    private val _lines = MutableStateFlow(emptyList<String>())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun add(line: String) {
        val text = line.replace(colors, "").trim()
        if (text.isEmpty()) return
        val time = LocalTime.now().truncatedTo(ChronoUnit.SECONDS)
        _lines.update { (it + "$time  ${Redaction.clean(text)}").takeLast(500) }
    }

    fun clear() {
        _lines.value = emptyList()
    }

    /** What the share button sends. The server name is left out on purpose. */
    fun report(transport: String): String {
        val header = "Meower SIP ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
            "Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}, $transport"
        return (listOf(header) + _lines.value).joinToString("\n")
    }

    private companion object {
        val colors = Regex("\u001B\\[[0-9;]*m")
    }
}
