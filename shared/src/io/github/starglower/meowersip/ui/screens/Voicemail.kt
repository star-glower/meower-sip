package io.github.starglower.meowersip.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.core.VoicemailMessage
import io.github.starglower.meowersip.core.durationText
import io.github.starglower.meowersip.ui.Avatar
import io.github.starglower.meowersip.ui.EmptyState
import io.github.starglower.meowersip.ui.Group
import io.github.starglower.meowersip.ui.Line
import io.github.starglower.meowersip.ui.ListRow
import io.github.starglower.meowersip.ui.LocalNavigator
import io.github.starglower.meowersip.ui.LocalWithMicrophone
import io.github.starglower.meowersip.ui.Page
import io.github.starglower.meowersip.ui.Screen
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.ago
import io.github.starglower.meowersip.ui.digits
import io.github.starglower.meowersip.ui.glass.GlassButton
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.group
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.solidCard
import io.github.starglower.meowersip.ui.t
import io.github.starglower.meowersip.ui.voicemailText
import kotlinx.coroutines.launch

/**
 * With the server script: the messages themselves. Without it: how many wait, and a call to the mailbox.
 */
@Composable
fun VoicemailScreen(app: MeowerApp) {
    val store by app.store.state.collectAsStateWithLifecycle()
    val box by app.voicemail.state.collectAsStateWithLifecycle()
    val waiting by app.phone.voicemailCount.collectAsStateWithLifecycle()
    val lines by app.phone.lines.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val withMicrophone = LocalWithMicrophone.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<VoicemailMessage?>(null) }
    var isPulled by remember { mutableStateOf(false) }
    val mailbox = store.account?.voicemailNumber.orEmpty()
    val callMailbox = { withMicrophone { app.phone.place(mailbox) } }

    // The server's count changes when a message arrives or is heard elsewhere.
    LaunchedEffect(waiting, box.isSetUp) { app.voicemail.refresh() }
    DisposableEffect(Unit) { onDispose { app.voicemail.player.stop() } }

    if (!box.isSetUp) {
        Screen(title = t(R.string.tab_voicemail)) {
            item {
                val title = if (waiting > 0) "$waiting ${t(R.string.voicemail_new)}" else t(R.string.voicemail_empty_title)
                EmptyState(Icons.Rounded.Voicemail, title, t(R.string.voicemail_empty_message)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (mailbox.isNotEmpty()) {
                            GlassButton(t(R.string.voicemail_call, mailbox), callMailbox, icon = Icons.Rounded.Call, isProminent = true)
                        }
                        GlassButton(t(R.string.voicemail_setup_button), { nav.open(Page.Voicemail) })
                    }
                }
            }
        }
        return
    }

    PullToRefreshBox(isPulled, {
        scope.launch {
            isPulled = true
            app.voicemail.refresh()
            isPulled = false
        }
    }) {
        Screen(
            title = t(R.string.tab_voicemail),
            actions = {
                if (!store.isDemo) GlassIcon(Icons.Rounded.Tune, t(R.string.voicemail_setup_title), { nav.open(Page.Voicemail) })
                if (mailbox.isNotEmpty()) GlassIcon(Icons.Rounded.Call, t(R.string.voicemail_call, mailbox), callMailbox)
            },
        ) {
            val problem = box.problem
            if (problem != null) {
                item(key = "problem") {
                    Group {
                        ListRow(t(problem.voicemailText), icon = Icons.Rounded.Warning, color = palette.orange)
                        Line()
                        ListRow(t(R.string.check_retry), color = palette.accent, onClick = { scope.launch { app.voicemail.refresh() } })
                    }
                }
            }
            if (box.messages.isEmpty() && problem == null && !box.isLoading) {
                item(key = "empty") { EmptyState(Icons.Rounded.Voicemail, t(R.string.voicemail_none), "") }
            }
            group(null, box.messages, { it.id }) { message ->
                val name = app.store.name(message.from) ?: message.name?.takeUnless { it.isEmpty() || it == message.from }
                Column {
                    MessageRow(message, name, lines[message.from]) {
                        open = if (open == message.id) null else message.id
                        app.voicemail.player.stop()
                    }
                    AnimatedVisibility(open == message.id, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Player(app, message, box.waveforms[message.id].orEmpty(), callBack = {
                            app.voicemail.player.stop()
                            withMicrophone { app.phone.place(message.from) }
                        }) { deleting = message }
                    }
                }
            }
        }
    }

    deleting?.let { message ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(t(R.string.voicemail_delete_title)) },
            text = { Text(t(R.string.voicemail_delete_hint)) },
            confirmButton = {
                TextButton({
                    deleting = null
                    app.scope.launch { app.voicemail.delete(message) }
                }) { Text(t(R.string.common_delete), color = palette.red) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text(t(R.string.common_cancel)) } },
            containerColor = palette.solidCard,
        )
    }
}

@Composable
private fun MessageRow(message: VoicemailMessage, name: String?, line: LineState?, toggle: () -> Unit) {
    val new = t(R.string.voicemail_isNew)
    ListRow(
        title = "", onClick = toggle,
        leading = {
            Box(
                Modifier.size(9.dp).background(if (message.isNew) palette.accent else palette.accent.copy(alpha = 0f), CircleShape)
                    .semantics { if (message.isNew) contentDescription = new },
            )
            Avatar(name, message.from, line = line)
        },
        body = {
            Text(
                name ?: message.from.ifEmpty { t(R.string.voicemail_unknown) }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (message.isNew) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                listOfNotNull(message.from.takeIf { name != null && it.isNotEmpty() }, durationText(message.seconds)).joinToString(" · "),
                style = Type.small.digits, color = palette.secondary,
            )
        },
    ) { Text(ago((message.date * 1000).toLong()), style = Type.small, color = palette.secondary, textAlign = TextAlign.End) }
}

@Composable
private fun Player(app: MeowerApp, message: VoicemailMessage, peaks: List<Float>, callBack: () -> Unit, delete: () -> Unit) {
    val player = app.voicemail.player
    val state by player.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val isCurrent = state.current == message.id
    val isPlaying = isCurrent && state.isPlaying
    var progress by remember { mutableFloatStateOf(0f) }
    var position by remember { mutableIntStateOf(0) }
    LaunchedEffect(message.id) { app.voicemail.load(message) }
    LaunchedEffect(isCurrent, state) {
        do {
            progress = if (isCurrent) player.progress else 0f
            position = if (isCurrent) player.position else 0
            if (isPlaying) withFrameNanos {}
        } while (isPlaying)
    }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        WaveformBar(peaks, progress) { if (isCurrent) player.seek(it) }
        Row(Modifier.padding(top = 2.dp, bottom = 12.dp)) {
            Text(durationText(position / 1000L), style = Type.tiny.digits, color = palette.secondary)
            Spacer(Modifier.weight(1f))
            Text(durationText(message.seconds), style = Type.tiny.digits, color = palette.secondary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassButton(
                t(if (isPlaying) R.string.voicemail_pause else R.string.voicemail_play),
                { scope.launch { app.voicemail.togglePlayback(message) } }, Modifier.weight(1f),
                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, isProminent = true,
            )
            if (message.from.isNotEmpty()) GlassIcon(Icons.Rounded.Call, t(R.string.voicemail_callBack), callBack, size = 52.dp)
            GlassIcon(Icons.Rounded.Delete, t(R.string.common_delete), delete, size = 52.dp)
        }
    }
}

/** The recording's loudness as bars; drag across it to move through the message. */
@Composable
private fun WaveformBar(peaks: List<Float>, progress: Float, seek: (Float) -> Unit) {
    val played = palette.accent
    val rest = palette.secondary.copy(alpha = 0.35f)
    val label = t(R.string.voicemail_position)
    Canvas(
        Modifier.fillMaxWidth().height(46.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                setProgress {
                    seek(it)
                    true
                }
            }
            .pointerInput(seek) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    seek(down.position.x / size.width)
                    horizontalDrag(down.id) { change ->
                        change.consume()
                        seek(change.position.x / size.width)
                    }
                }
            },
    ) {
        // Level bars until the recording is here, or if its shape is unknown.
        val values = peaks.ifEmpty { List(48) { 0.12f } }
        val step = size.width / values.size
        values.forEachIndexed { index, peak ->
            val height = maxOf(3.dp.toPx(), peak * size.height)
            drawRoundRect(
                if (index.toFloat() / values.size < progress) played else rest, Offset(index * step + step * 0.2f, (size.height - height) / 2),
                Size(step * 0.6f, height), CornerRadius(step * 0.3f),
            )
        }
    }
}
