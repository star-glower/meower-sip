// What the shared screens in shared/src need from Android. The desktop app has a file of the same name.
package io.github.starglower.meowersip.ui

import android.app.Activity
import android.app.LocaleManager
import android.app.UiModeManager
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.LocaleList
import android.provider.Settings
import android.text.format.DateUtils
import android.view.HapticFeedbackConstants
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.ui.screens.Component

@Composable
fun t(@StringRes id: Int, vararg values: Any) = stringResource(id, *values)

@Composable
fun creatorPicture() = painterResource(R.drawable.creator)

@Composable
fun BackHandler(isOn: Boolean = true, goBack: () -> Unit) = androidx.activity.compose.BackHandler(isOn, goBack)

/** The name of a button, shown while a mouse rests on it. */
@Composable
fun Hint(text: String?, modifier: Modifier, content: @Composable (Modifier) -> Unit) = content(modifier)

/** For the Enter key of a computer. */
@Composable
fun ConfirmHandler(isOn: Boolean, confirm: () -> Unit) {}

/** "10 min. ago", "Yesterday", in the app's language. */
fun ago(milliseconds: Long): String = DateUtils.getRelativeTimeSpanString(
    milliseconds, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL,
).toString()

class TextClipboard(private val clipboard: Clipboard, private val context: Context) {
    suspend fun copy(text: String) = clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text)))
    suspend fun paste(): String? =
        clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}

@Composable
fun rememberTextClipboard(): TextClipboard {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    return remember(clipboard, context) { TextClipboard(clipboard, context) }
}

@Composable
fun rememberShare(): (String) -> Unit {
    val context = LocalContext.current
    return { text ->
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }
}

/** Opens Android's settings for this app. */
@Composable
fun rememberOpenSettings(): (() -> Unit)? {
    val context = LocalContext.current
    return { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
}

@Composable
fun rememberLeaveCall(): () -> Unit {
    val activity = LocalActivity.current
    return { activity?.moveTaskToBack(true) }
}

/** The clock and its neighbours turn white, as the call screen is always dark. */
@Composable
fun CallScreenShown() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window ?: return@DisposableEffect onDispose {}
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false
        bars.isAppearanceLightNavigationBars = false
        onDispose {
            bars.isAppearanceLightStatusBars = before.first
            bars.isAppearanceLightNavigationBars = before.second
        }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    this as? Activity ?: (this as? ContextWrapper)?.baseContext?.findActivity()

/** A small tap, and the short tone of each key if the person has dial pad tones switched on. */
@Composable
fun rememberKeyPress(isSilent: Boolean): (Char) -> Unit {
    val view = LocalView.current
    val context = LocalContext.current
    val tones = remember(isSilent) {
        val wanted = Settings.System.getInt(context.contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 1
        if (isSilent || !wanted) null else runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 60) }.getOrNull()
    }
    DisposableEffect(tones) { onDispose { tones?.release() } }
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    return { key ->
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val tone = when (key) {
            in '0'..'9' -> ToneGenerator.TONE_DTMF_0 + (key - '0')
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> null
        }
        if (tone != null && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) tones?.startTone(tone, 120)
    }
}

/** The language chosen for this app, which Android also shows in its own settings. */
@Composable
fun rememberLanguage(): Pair<String?, (String?) -> Unit> {
    val manager = LocalContext.current.getSystemService(LocaleManager::class.java)
    val chosen = manager.applicationLocales.takeUnless { it.isEmpty }?.get(0)?.toLanguageTag()
    return chosen to { manager.applicationLocales = if (it == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(it) }
}

@Composable
fun rememberAppearance(): Pair<Appearance, (Appearance) -> Unit> {
    val context = LocalContext.current
    // Android remembers the choice but does not tell, so it is noted here as well.
    val notes = remember { context.getSharedPreferences("look", Context.MODE_PRIVATE) }
    var mode by remember { mutableIntStateOf(notes.getInt("night", UiModeManager.MODE_NIGHT_AUTO)) }
    val modes = mapOf(
        Appearance.SYSTEM to UiModeManager.MODE_NIGHT_AUTO,
        Appearance.LIGHT to UiModeManager.MODE_NIGHT_NO,
        Appearance.DARK to UiModeManager.MODE_NIGHT_YES,
    )
    return modes.entries.first { it.value == mode }.key to { chosen ->
        mode = modes.getValue(chosen)
        notes.edit { putInt("night", mode) }
        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(mode)
    }
}

/** At the top of the settings. */
@Composable
fun BeforeAccount(staysReachable: Boolean) = Reachability(staysReachable)

/** Settings that only make sense on this kind of device. */
@Composable
fun DeviceSettings(app: MeowerApp, staysReachable: Boolean) = Group {
    ToggleRow(t(R.string.reach_title), staysReachable, t(R.string.reach_hint)) { app.store.setStayReachable(it) }
}

val platformComponents = listOf(
    Component("AndroidX, Jetpack Compose", R.string.about_role_interface, "Apache-2.0", "license-openssl"),
)
