// What the shared screens in shared/src need from a computer. The Android app has a file of the same name.
package io.github.starglower.meowersip.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.engine.SoundDevice
import io.github.starglower.meowersip.system.Device
import io.github.starglower.meowersip.system.LoginItem
import io.github.starglower.meowersip.system.Os
import io.github.starglower.meowersip.system.Preferences
import io.github.starglower.meowersip.ui.screens.Component
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.jetbrains.skia.Image

// Texts

/** All texts of one language, in the order of [R.string]. */
class Texts private constructor(private val all: List<String>) {
    operator fun get(id: Int, vararg values: Any): String = if (values.isEmpty()) all[id] else all[id].format(*values)

    companion object {
        /** As the system had it before the app chose anything. */
        private val system: Locale = Locale.getDefault()

        /** null follows the system. Dates and sorting follow too. */
        fun of(language: String?): Texts {
            val locale = if (language == null) system else Locale.forLanguageTag(language)
            Locale.setDefault(locale)
            val name = when {
                locale.language == "ro" && locale.country == "MD" -> "ro-MD"
                locale.language in setOf("de", "ru", "ro") -> locale.language
                else -> "en"
            }
            val text = checkNotNull(Texts::class.java.getResourceAsStream("/texts/$name.json")).use { it.readBytes().decodeToString() }
            return Texts(Json.decodeFromString(text))
        }
    }
}

val LocalTexts = staticCompositionLocalOf<Texts> { error("no texts") }
val LocalPreferences = staticCompositionLocalOf<Preferences> { error("no preferences") }

@Composable
fun t(id: Int, vararg values: Any) = LocalTexts.current.get(id, *values)

/** "14:32" today, "Tue 14:32" this week, then the date. */
fun ago(milliseconds: Long): String {
    val time = Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault())
    val clock = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    val today = LocalDate.now()
    return when {
        time.toLocalDate() == today -> clock.format(time)
        time.toLocalDate() > today.minusDays(6) -> DateTimeFormatter.ofPattern("EEE ").format(time) + clock.format(time)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).format(time)
    }
}

@Composable
fun rememberLanguage(): Pair<String?, (String?) -> Unit> {
    val preferences = LocalPreferences.current
    val state by preferences.state.collectAsStateWithLifecycle()
    return state.language to { language -> preferences.change { it.copy(language = language) } }
}

@Composable
fun rememberAppearance(): Pair<Appearance, (Appearance) -> Unit> {
    val preferences = LocalPreferences.current
    val state by preferences.state.collectAsStateWithLifecycle()
    return state.appearance to { appearance -> preferences.change { it.copy(appearance = appearance) } }
}

// Pictures

fun bundledPicture(name: String) =
    BitmapPainter(Image.makeFromEncoded(checkNotNull(Texts::class.java.getResourceAsStream("/$name")).use { it.readBytes() }).toComposeImageBitmap())

@Composable
fun creatorPicture() = remember { bundledPicture("creator.webp") }

// Keys and the clipboard

/** What a key does right now; the last one that is on wins. */
class KeyAction {
    private val handlers = mutableStateListOf<Pair<() -> Boolean, () -> Unit>>()

    fun press(): Boolean {
        val (_, act) = handlers.lastOrNull { (isOn, _) -> isOn() } ?: return false
        act()
        return true
    }

    fun add(isOn: () -> Boolean, act: () -> Unit): () -> Unit {
        val handler = isOn to act
        handlers += handler
        return { handlers -= handler }
    }
}

val LocalEscape = staticCompositionLocalOf { KeyAction() }
val LocalEnter = staticCompositionLocalOf { KeyAction() }

@Composable
fun BackHandler(isOn: Boolean = true, goBack: () -> Unit) = LocalEscape.current.Handler(isOn, goBack)

/** Enter presses the main button of a page. */
@Composable
fun ConfirmHandler(isOn: Boolean, confirm: () -> Unit) = LocalEnter.current.Handler(isOn, confirm)

@Composable
private fun KeyAction.Handler(isOn: Boolean, act: () -> Unit) {
    val nowOn by rememberUpdatedState(isOn)
    val nowAct by rememberUpdatedState(act)
    DisposableEffect(this) {
        val remove = add({ nowOn }) { nowAct() }
        onDispose { remove() }
    }
}

/** The name of a button, shown while the mouse rests on it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Hint(text: String?, modifier: Modifier, content: @Composable (Modifier) -> Unit) {
    if (text == null) return content(modifier)
    TooltipArea(
        {
            Surface(color = palette.solidCard, contentColor = palette.text, shape = RoundedCornerShape(10.dp), shadowElevation = 5.dp) {
                Text(text, Modifier.padding(horizontal = 11.dp, vertical = 6.dp), style = Type.small)
            }
        },
        modifier, delayMillis = 600, tooltipPlacement = TooltipPlacement.ComponentRect(offset = DpOffset(0.dp, 6.dp)),
    ) { content(Modifier) }
}

object TextClipboard {
    private val clipboard get() = Toolkit.getDefaultToolkit().systemClipboard

    fun copy(text: String) {
        runCatching { clipboard.setContents(StringSelection(text), null) }
    }

    fun paste(): String? = runCatching { clipboard.getData(DataFlavor.stringFlavor) as? String }.getOrNull()
    fun pastePicture(): java.awt.Image? = runCatching { clipboard.getData(DataFlavor.imageFlavor) as? java.awt.Image }.getOrNull()
}

@Composable
fun rememberTextClipboard() = TextClipboard

/** There is nothing to share with on a computer, so it goes to the clipboard, and says so. */
@Composable
fun rememberShare(): (String) -> Unit {
    val messages = LocalMessages.current
    val copied = t(R.string.desktop_copied)
    return { text ->
        TextClipboard.copy(text)
        messages.show(copied)
    }
}

/** A line of glass at the bottom for a moment. */
class Messages {
    var current by mutableStateOf<String?>(null)
        private set

    fun show(text: String) {
        current = text
    }

    fun clear() {
        current = null
    }
}

val LocalMessages = staticCompositionLocalOf { Messages() }

/** Where the system keeps apps away from the microphone. */
@Composable
fun rememberOpenSettings(): (() -> Unit)? {
    val address = when (Device.os) {
        Os.WINDOWS -> "ms-settings:privacy-microphone"
        Os.MAC -> "x-apple.systempreferences:com.apple.preference.security?Privacy_Microphone"
        Os.LINUX -> return null
    }
    return { runCatching { Desktop.getDesktop().browse(URI(address)) } }
}

/** The window stays: a call never hides it. */
@Composable
fun rememberLeaveCall(): () -> Unit = {}

@Composable
fun CallScreenShown() {}

/** Keys on a computer already click. */
@Composable
fun rememberKeyPress(isSilent: Boolean): (Char) -> Unit = {}

// Settings

/** Android has to be asked for things before calls can come through; a computer does not. */
@Composable
fun Reachability(staysReachable: Boolean) {}

@Composable
fun BeforeAccount(staysReachable: Boolean) {}

@Composable
fun DeviceSettings(app: MeowerApp, staysReachable: Boolean) {
    val state by app.preferences.state.collectAsStateWithLifecycle()
    var devices by remember { mutableStateOf(emptyList<SoundDevice>()) }
    var asked by remember { mutableStateOf(0) }
    LaunchedEffect(asked) { devices = withContext(Dispatchers.IO) { SoundDevice.all() } }
    Group(t(R.string.audio_title), t(R.string.desktop_sound_hint)) {
        DeviceRow(t(R.string.desktop_microphone), devices.filter { it.isInput }, state.microphone, { asked++ }) { id ->
            app.preferences.change { it.copy(microphone = id) }
        }
        Line()
        DeviceRow(t(R.string.desktop_speaker), devices.filterNot { it.isInput }, state.speaker, { asked++ }) { id ->
            app.preferences.change { it.copy(speaker = id) }
        }
    }
    Group {
        ToggleRow(t(R.string.reach_title), staysReachable, t(R.string.reach_hint)) { app.store.setStayReachable(it) }
        if (LoginItem.isPossible) {
            var startsAlone by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { startsAlone = withContext(Dispatchers.IO) { LoginItem.isOn } }
            Line()
            ToggleRow(t(R.string.desktop_login), startsAlone) { on ->
                LoginItem.set(on)
                startsAlone = LoginItem.isOn
            }
        }
    }
}

@Composable
private fun DeviceRow(title: String, devices: List<SoundDevice>, chosen: String, onOpen: () -> Unit, choose: (String) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val system = t(R.string.audio_system)
    ListRow(title, detail = devices.firstOrNull { it.id == chosen }?.name ?: system, opens = true, onClick = {
        onOpen()
        isOpen = true
    }) {
        Box {
            DropdownMenu(isOpen, { isOpen = false }, containerColor = palette.solidCard) {
                for ((id, name) in listOf("" to system) + devices.map { it.id to it.name }) {
                    DropdownMenuItem(
                        { Text(name, fontWeight = if (id == chosen) FontWeight.Bold else null, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        {
                            isOpen = false
                            choose(id)
                        },
                    )
                }
            }
        }
    }
}

val platformComponents = listOf(
    Component("Compose Multiplatform", R.string.about_role_interface, "Apache-2.0", "license-openssl"),
    Component("Skia", R.string.about_role_drawing, "BSD-3-Clause", "license-skia"),
    Component("OpenJDK", R.string.about_role_java, "GPL-2.0 + CPE", "license-openjdk"),
)
