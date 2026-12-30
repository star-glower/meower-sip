package io.github.starglower.meowersip.ui.screens

import android.content.ClipData
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.CallRecord
import io.github.starglower.meowersip.core.DialString
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.core.Suggestion
import io.github.starglower.meowersip.ui.Avatar
import io.github.starglower.meowersip.ui.Frame
import io.github.starglower.meowersip.ui.LocalNavigator
import io.github.starglower.meowersip.ui.LocalWithMicrophone
import io.github.starglower.meowersip.ui.StatusPill
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.digits
import io.github.starglower.meowersip.ui.glass.GlassCircle
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.t
import io.github.starglower.meowersip.ui.text
import kotlinx.coroutines.launch

private val keys = listOf(
    "1" to "", "2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO",
    "7" to "PQRS", "8" to "TUV", "9" to "WXYZ", "*" to "", "0" to "+", "#" to "",
)

/** The twelve glass keys, used for dialling and for tones during a call. */
@Composable
fun DialPad(keySize: Dp = 78.dp, spacing: Dp = 14.dp, offersPlus: Boolean = true, isSilent: Boolean = false, tap: (Char) -> Unit) {
    val view = LocalView.current
    val clicks = rememberKeyTones(isSilent)
    fun press(key: Char) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        clicks(key)
        tap(key)
    }
    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        for (row in keys.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing * 1.7f)) {
                for ((digit, letters) in row) {
                    // Holding 0 types "+" while dialling; tones have no "+".
                    val plus = if (digit == "0" && offersPlus) ({ press('+') }) else null
                    GlassCircle(digit, { press(digit[0]) }, size = keySize, onLongClick = plus) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(digit, fontSize = (keySize.value * 0.41f).sp, lineHeight = (keySize.value * 0.45f).sp, fontWeight = FontWeight.Normal)
                            Text(letters, Modifier.height(13.dp), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        }
                    }
                }
            }
        }
    }
}

/** The short tone of each key, if the person has dial pad tones switched on. */
@Composable
private fun rememberKeyTones(isSilent: Boolean): (Char) -> Unit {
    val context = LocalContext.current
    val tones = remember(isSilent) {
        val wanted = Settings.System.getInt(context.contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 1
        if (isSilent || !wanted) null else runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 60) }.getOrNull()
    }
    DisposableEffect(tones) { onDispose { tones?.release() } }
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    return { key ->
        val tone = when (key) {
            in '0'..'9' -> ToneGenerator.TONE_DTMF_0 + (key - '0')
            '*' -> ToneGenerator.TONE_DTMF_S
            '#' -> ToneGenerator.TONE_DTMF_P
            else -> null
        }
        if (tone != null && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) tones?.startTone(tone, 120)
    }
}

/** The keypad as its own tab, on a phone. */
@Composable
fun KeypadScreen(app: MeowerApp) {
    val store by app.store.state.collectAsStateWithLifecycle()
    val status by app.phone.status.collectAsStateWithLifecycle()
    Frame(leading = { StatusPill(status, store.isDemo, store.account?.username.orEmpty()) }, actions = { PasteButton(app) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) { DialerContent(app, hasPaste = false) }
    }
}

/** The keypad next to the calls, on a tablet. */
@Composable
fun Dialer(app: MeowerApp, modifier: Modifier = Modifier) = Box(modifier.fillMaxSize().padding(top = 40.dp, bottom = 24.dp)) {
    DialerContent(app, hasPaste = true)
}

@Composable
private fun PasteButton(app: MeowerApp) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    GlassIcon(Icons.Rounded.ContentPaste, t(R.string.common_paste), {
        scope.launch {
            val clip = clipboard.getClipEntry()?.clipData ?: return@launch
            if (clip.itemCount > 0) app.navigator.number += DialString.clean(clip.getItemAt(0).coerceToText(app).toString())
        }
    })
}

/** Dial pad with suggestions. The number is kept as text, so leading zeros, * and # survive. */
@Composable
private fun DialerContent(app: MeowerApp, hasPaste: Boolean) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val nav = LocalNavigator.current
    val withMicrophone = LocalWithMicrophone.current
    val store by app.store.state.collectAsStateWithLifecycle()
    val lines by app.phone.lines.collectAsStateWithLifecycle()
    val number = nav.number
    val rows = if (maxHeight > 620.dp) 4 else 3
    val suggestions = remember(number, store.contacts, store.history, rows) {
        Suggestion.matching(number, store.contacts, store.history, rows)
    }
    // Keys shrink on short screens rather than being cut off.
    val keySize = ((maxHeight - 250.dp) / 5.6f).coerceIn(56.dp, 82.dp)
    val above = (maxHeight - keySize * 5.6f - 74.dp).coerceAtLeast(132.dp)
    fun call(target: String) = withMicrophone {
        app.phone.place(target)
        nav.number = ""
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Always takes the same height, so the keys never jump while typing.
        Column(
            Modifier.widthIn(max = 360.dp).fillMaxWidth().height(above),
            verticalArrangement = Arrangement.Bottom,
        ) {
            suggestions.forEach { SuggestionRow(it, number, lines[it.number], { nav.number = it.number }) { call(it.number) } }
        }
        NumberField(number, hasPaste, app)
        DialPad(keySize, keySize * 0.18f) { nav.number += it }
        Spacer(Modifier.height(keySize * 0.2f))
        Row(horizontalArrangement = Arrangement.spacedBy(keySize * 0.31f), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(keySize))
            GlassIcon(Icons.Rounded.Call, t(R.string.keypad_call), {
                if (number.isEmpty()) {
                    // Like a desk phone: call with an empty field brings back the last number.
                    nav.number = store.history.firstOrNull { it.direction == CallRecord.Direction.OUTGOING }?.number.orEmpty()
                } else {
                    call(number)
                }
            }, size = keySize, iconSize = keySize * 0.42f, tint = palette.green)
            Box(
                Modifier.size(keySize).alpha(if (number.isEmpty()) 0f else 1f).combinedClickable(
                    interactionSource = null, indication = null, enabled = number.isNotEmpty(), role = Role.Button,
                    onLongClick = { nav.number = "" }, onClick = { nav.number = number.dropLast(1) },
                ),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.Backspace, t(R.string.keypad_delete), Modifier.size(28.dp)) }
        }
    }
}

@Composable
private fun NumberField(number: String, hasPaste: Boolean, app: MeowerApp) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val label = t(R.string.keypad_number)
    val size = when {
        number.length <= 11 -> 36.sp
        number.length <= 16 -> 28.sp
        else -> 20.sp
    }
    Row(Modifier.widthIn(max = 360.dp).fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
        if (hasPaste) Spacer(Modifier.width(46.dp))
        Text(
            number,
            Modifier.weight(1f).combinedClickable(
                interactionSource = null, indication = null, enabled = number.isNotEmpty(), onClick = {}, onLongClickLabel = t(R.string.common_copy),
                onLongClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, number))) } },
            ).semantics { contentDescription = "$label $number" },
            style = TextStyle(fontSize = size, fontWeight = FontWeight.Medium).digits, textAlign = TextAlign.Center, maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
        )
        if (hasPaste) PasteButton(app)
    }
}

@Composable
private fun SuggestionRow(suggestion: Suggestion, typed: String, line: LineState?, fill: () -> Unit, call: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        val state = line?.let { t(it.text) }.orEmpty()
        Row(
            Modifier.weight(1f).clickable(onClick = fill).padding(vertical = 5.dp)
                .semantics(mergeDescendants = true) { contentDescription = "${suggestion.number} ${suggestion.name.orEmpty()} $state" },
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(suggestion.name, suggestion.number, 34.dp, line)
            val accent = palette.accent
            // The digits already typed stand out.
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(typed) }
                    append(suggestion.number.drop(typed.length))
                },
                style = Type.body.digits,
            )
            Text(suggestion.name.orEmpty(), color = palette.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(44.dp).clickable(role = Role.Button, onClick = call), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Call, t(R.string.keypad_call) + " " + suggestion.number, Modifier.size(23.dp), tint = palette.green)
        }
    }
}
