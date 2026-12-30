package io.github.starglower.meowersip.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ContactSupport
import androidx.compose.material.icons.automirrored.rounded.PhoneForwarded
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.SwapCalls
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.CallPurpose
import io.github.starglower.meowersip.core.ContactBook
import io.github.starglower.meowersip.core.DialString
import io.github.starglower.meowersip.core.durationText
import io.github.starglower.meowersip.phone.ActiveCall
import io.github.starglower.meowersip.phone.AudioRoute
import io.github.starglower.meowersip.phone.Consultation
import io.github.starglower.meowersip.phone.PhoneController
import io.github.starglower.meowersip.ui.AmbientBackground
import io.github.starglower.meowersip.ui.Avatar
import io.github.starglower.meowersip.ui.BackHandler
import io.github.starglower.meowersip.ui.Group
import io.github.starglower.meowersip.ui.ListRow
import io.github.starglower.meowersip.ui.LocalBarHeight
import io.github.starglower.meowersip.ui.LocalRoom
import io.github.starglower.meowersip.ui.LocalWithMicrophone
import io.github.starglower.meowersip.ui.Room
import io.github.starglower.meowersip.ui.Screen
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.digits
import io.github.starglower.meowersip.ui.glass.GlassButton
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.glass.LocalBackdrop
import io.github.starglower.meowersip.ui.glass.glass
import io.github.starglower.meowersip.ui.group
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.rememberLeaveCall
import io.github.starglower.meowersip.ui.solidCard
import io.github.starglower.meowersip.ui.t
import io.github.starglower.meowersip.ui.text
import kotlinx.coroutines.delay

private enum class Panel { NONE, KEYPAD, TRANSFER }

/** The screen during a call. A notification covers everywhere else. */
@Composable
fun InCallScreen(app: MeowerApp, call: ActiveCall) {
    val phone = app.phone
    val backdrop = rememberLayerBackdrop()
    val room = LocalRoom.current
    var panel by remember { mutableStateOf(Panel.NONE) }
    LaunchedEffect(call.connectedSince == null) { if (call.connectedSince == null) panel = Panel.NONE }
    // The call goes on; leaving the app shows it in the notification.
    val leave = rememberLeaveCall()
    BackHandler { if (panel != Panel.NONE) panel = Panel.NONE else leave() }

    Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) {}) {
        AmbientBackground(Modifier.layerBackdrop(backdrop))
        CompositionLocalProvider(LocalBackdrop provides backdrop, LocalBarHeight provides 0.dp) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // On a tablet the tones are always at hand, so there is nothing to open.
                val hasPad = room == Room.WIDE && call.connectedSince != null && call.purpose == CallPurpose.ORDINARY && !call.isAskingReason
                val isFlat = maxHeight < 480.dp
                Row(
                    Modifier.fillMaxSize().safeDrawingPadding(), Arrangement.spacedBy(48.dp, Alignment.CenterHorizontally),
                    Alignment.CenterVertically,
                ) {
                    val actions = Actions(phone, call, room == Room.WIDE) { panel = it }
                    if (isFlat) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Who(call, 84) }
                        Column(Modifier.weight(1.2f), horizontalAlignment = Alignment.CenterHorizontally) { Controls(app, actions) }
                    } else {
                        Column(
                            Modifier.widthIn(max = 480.dp).fillMaxHeight().weight(1f, fill = false).padding(horizontal = 24.dp, vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Spacer(Modifier.weight(0.7f))
                            Who(call, 124)
                            Spacer(Modifier.weight(1f))
                            Controls(app, actions)
                        }
                    }
                    AnimatedVisibility(hasPad, enter = slideInHorizontally { it / 2 } + fadeIn(), exit = fadeOut()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            Text(t(R.string.call_pad), style = Type.headline, color = palette.secondary)
                            DialPad(offersPlus = false, isSilent = true) { phone.send(it) }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(panel != Panel.NONE, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
            val under = rememberLayerBackdrop()
            var last by remember { mutableStateOf(panel) }
            LaunchedEffect(panel) { if (panel != Panel.NONE) last = panel }
            AmbientBackground(Modifier.layerBackdrop(under))
            CompositionLocalProvider(LocalBackdrop provides under) {
                if (last == Panel.TRANSFER) TransferPanel(app) { panel = Panel.NONE } else TonePanel(phone) { panel = Panel.NONE }
            }
        }
    }
}

private class Actions(val phone: PhoneController, val call: ActiveCall, val hasPad: Boolean, val open: (Panel) -> Unit)

/** Who it is and what is going on. While asking a colleague, who is waiting stays in view at the top. */
@Composable
private fun ColumnScope.Who(call: ActiveCall, size: Int) {
    val second = call.consult?.takeUnless { call.isOver }
    if (second != null) {
        Row(
            Modifier.glass().padding(horizontal = 16.dp, vertical = 9.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(call.name, call.number, 36.dp)
            Text(t(R.string.consult_waiting, call.title), style = Type.small.copy(fontWeight = FontWeight.Medium), maxLines = 2)
            Icon(Icons.Rounded.Pause, null, Modifier.size(20.dp), tint = palette.secondary)
        }
        Spacer(Modifier.height(18.dp))
    }
    if (call.isSecure) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(15.dp), tint = palette.secondary)
            Text(t(R.string.call_encrypted), style = Type.small, color = palette.secondary)
        }
    }
    val isWaiting = if (second != null) second.connectedSince == null
    else call.phase == ActiveCall.Phase.Ringing || call.phase == ActiveCall.Phase.Incoming
    val name = if (second != null) second.name else call.name
    val number = second?.number ?: call.number
    Box(Modifier.size((size * 1.75f).dp), contentAlignment = Alignment.Center) {
        if (isWaiting) RingingRings(size)
        Avatar(name, number, size.dp)
    }
    Text(
        second?.title ?: call.title, style = Type.hero.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    // A withheld number arrives as "Anonymous" twice.
    if (name != null && !name.equals(number, ignoreCase = true)) Text(number, style = Type.title.copy(fontWeight = FontWeight.Normal).digits, color = palette.secondary)
    Text(
        if (second != null) consultStatus(call, second) else status(call), Modifier.padding(top = 6.dp),
        style = Type.headline.copy(fontWeight = FontWeight.Medium).digits, color = palette.secondary, textAlign = TextAlign.Center,
    )
}

@Composable
private fun status(call: ActiveCall): String {
    val phase = call.phase
    return when {
        call.isAskingReason && phase != ActiveCall.Phase.Incoming -> t(R.string.ask_asking)
        call.isTransferring && !call.isOver -> t(R.string.call_transferring)
        phase == ActiveCall.Phase.Dialing -> t(R.string.call_calling)
        phase == ActiveCall.Phase.Ringing -> t(R.string.call_ringing)
        phase == ActiveCall.Phase.Connecting -> t(R.string.call_connecting)
        phase is ActiveCall.Phase.Ended -> t(phase.failure.text)
        phase is ActiveCall.Phase.Connected -> when {
            call.purpose == CallPurpose.LIVE_VOICEMAIL -> t(R.string.live_listening)
            call.purpose == CallPurpose.SCREENING -> t(R.string.screen_playing)
            call.isOnHold -> t(R.string.call_onHold)
            else -> clock(phase.since)
        }
        call.purpose == CallPurpose.SCREENING -> t(R.string.screen_incoming)
        call.purpose == CallPurpose.LIVE_VOICEMAIL -> t(R.string.live_incoming)
        else -> t(R.string.call_incoming)
    }
}

@Composable
private fun consultStatus(call: ActiveCall, second: Consultation): String = when {
    call.isTransferring -> t(R.string.call_transferring)
    second.connectedSince != null -> clock(second.connectedSince)
    second.isRinging -> t(R.string.call_ringing)
    else -> t(R.string.call_calling)
}

@Composable
private fun clock(since: Long): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - (now - since).coerceAtLeast(0) % 1000)
        }
    }
    return durationText((now - since) / 1000)
}

/** Rings spreading out from the avatar while a call is waiting. */
@Composable
private fun RingingRings(size: Int) {
    val color = palette.accent
    val time by rememberInfiniteTransition(label = "rings")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "ring")
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        for (index in 0..2) {
            val progress = (time + index / 3f) % 1f
            drawCircle(color.copy(alpha = (1 - progress) * 0.65f), size.dp.toPx() / 2 * (1 + progress * 0.72f), style = Stroke(2.dp.toPx()))
        }
    }
}

@Composable
private fun Controls(app: MeowerApp, actions: Actions) {
    val call = actions.call
    val phone = actions.phone
    val withMicrophone = LocalWithMicrophone.current
    val lines by phone.lines.collectAsStateWithLifecycle()
    val isLive = call.purpose == CallPurpose.LIVE_VOICEMAIL
    val isOn = !call.isOver
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(26.dp)) {
        when {
            call.phase == ActiveCall.Phase.Incoming -> {
                if (call.purpose == CallPurpose.ORDINARY && PhoneController.canAskReason(lines)) {
                    GlassButton(t(R.string.ask_button), { withMicrophone { phone.askReason() } }, icon = Icons.AutoMirrored.Rounded.ContactSupport)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), Arrangement.SpaceBetween) {
                    RoundButton(Icons.Rounded.CallEnd, t(if (isLive) R.string.live_ignore else R.string.call_decline), phone::hangUp, tint = palette.red)
                    RoundButton(
                        if (isLive) Icons.Rounded.Hearing else Icons.Rounded.Call, t(if (isLive) R.string.live_listen else R.string.call_answer),
                        { withMicrophone { phone.answer() } }, tint = palette.green,
                    )
                }
            }
            // Nothing to press while the server takes over.
            call.isAskingReason -> RoundButton(Icons.Rounded.CallEnd, t(R.string.call_end), phone::hangUp, tint = palette.red, enabled = isOn)
            isLive -> ButtonRow {
                RoundButton(Icons.Rounded.Close, t(R.string.live_stop), phone::hangUp, tint = palette.red, enabled = isOn)
                SpeakerButton(app, isOn)
                RoundButton(Icons.Rounded.Call, t(R.string.live_pickUp), { phone.send('1') }, tint = palette.green, enabled = call.connectedSince != null)
            }
            call.purpose == CallPurpose.SCREENING && call.connectedSince != null -> ButtonRow {
                RoundButton(Icons.Rounded.CallEnd, t(R.string.call_decline), { phone.send('3') }, tint = palette.red)
                RoundButton(Icons.Rounded.Voicemail, t(R.string.screen_voicemail), { phone.send('2') })
                RoundButton(Icons.Rounded.Call, t(R.string.screen_accept), { phone.send('1') }, tint = palette.green)
            }
            call.consult != null -> {
                val isTalking = call.consult.connectedSince != null
                ButtonRow {
                    RoundButton(Icons.Rounded.MicOff, t(R.string.call_mute), phone::toggleMute, isMarked = call.isMuted)
                    if (!actions.hasPad) {
                        RoundButton(Icons.Rounded.Dialpad, t(R.string.tab_keypad), { actions.open(Panel.KEYPAD) }, enabled = isTalking)
                    }
                    SpeakerButton(app, true)
                }
                ButtonRow {
                    RoundButton(Icons.AutoMirrored.Rounded.Undo, t(R.string.consult_back), phone::cancelConsult, tint = palette.red, enabled = !call.isTransferring)
                    RoundButton(Icons.Rounded.SwapCalls, t(R.string.consult_handOver), phone::handOver, tint = palette.green, enabled = isTalking && !call.isTransferring)
                }
            }
            else -> {
                val isTalking = call.connectedSince != null
                ButtonRow {
                    RoundButton(Icons.Rounded.MicOff, t(R.string.call_mute), phone::toggleMute, isMarked = call.isMuted, enabled = isOn)
                    // On a tablet the tones are next to this.
                    if (!actions.hasPad) {
                        RoundButton(Icons.Rounded.Dialpad, t(R.string.tab_keypad), { actions.open(Panel.KEYPAD) }, enabled = isTalking)
                    }
                    SpeakerButton(app, isOn)
                }
                ButtonRow {
                    RoundButton(Icons.Rounded.Pause, t(R.string.call_hold), phone::toggleHold, isMarked = call.isOnHold, enabled = isTalking)
                    RoundButton(Icons.Rounded.CallEnd, t(R.string.call_end), phone::hangUp, tint = palette.red, enabled = isOn)
                    RoundButton(
                        Icons.AutoMirrored.Rounded.PhoneForwarded, t(R.string.call_transfer), { actions.open(Panel.TRANSFER) },
                        enabled = isTalking && !call.isTransferring,
                    )
                }
            }
        }
    }
}

@Composable
private fun ButtonRow(content: @Composable () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) { content() }

/** A large round glass button with its name underneath. */
@Composable
private fun RoundButton(
    icon: ImageVector, title: String, onClick: () -> Unit, tint: Color = Color.Unspecified, isMarked: Boolean = false, enabled: Boolean = true,
) = Column(Modifier.width(94.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    GlassIcon(
        icon, title, onClick, Modifier.semantics { selected = isMarked }, size = 76.dp, iconSize = 32.dp,
        tint = if (isMarked) Color.White else tint, enabled = enabled, isHinted = false,
    )
    Text(title, Modifier.clearAndSetSemantics {}, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Speaker on or off. With a Bluetooth device around there is more to choose from. */
@Composable
private fun SpeakerButton(app: MeowerApp, enabled: Boolean) {
    val routes by app.phone.audio.routes.collectAsStateWithLifecycle()
    if (!routes.canChange) return
    var isOpen by remember { mutableStateOf(false) }
    val hasChoice = routes.needsList
    val current = routes.current?.kind
    Box {
        RoundButton(
            if (hasChoice && current != null) current.icon else Icons.AutoMirrored.Rounded.VolumeUp,
            if (hasChoice) t(R.string.audio_title) else t(R.string.call_speaker),
            { if (hasChoice) isOpen = true else app.phone.audio.toggleSpeaker() },
            isMarked = current == AudioRoute.Kind.SPEAKER, enabled = enabled,
        )
        DropdownMenu(isOpen, { isOpen = false }, containerColor = palette.solidCard) {
            routes.available.forEach { route ->
                val name = when (route.kind) {
                    AudioRoute.Kind.PHONE -> t(R.string.audio_phone)
                    AudioRoute.Kind.HEADSET -> t(R.string.audio_headset)
                    AudioRoute.Kind.SPEAKER -> t(R.string.call_speaker)
                    AudioRoute.Kind.BLUETOOTH -> route.name.ifEmpty { "Bluetooth" }
                    AudioRoute.Kind.DEVICE -> route.name.ifEmpty { t(R.string.audio_system) }
                }
                DropdownMenuItem(
                    { Text(name, fontWeight = if (route.key == routes.current?.key) FontWeight.Bold else null) },
                    {
                        isOpen = false
                        app.phone.audio.use(route)
                    },
                    leadingIcon = { Icon(route.kind.icon, null) },
                )
            }
        }
    }
}

private val AudioRoute.Kind.icon
    get() = when (this) {
        AudioRoute.Kind.PHONE -> Icons.Rounded.PhoneInTalk
        AudioRoute.Kind.HEADSET, AudioRoute.Kind.DEVICE -> Icons.Rounded.Headset
        AudioRoute.Kind.BLUETOOTH -> Icons.Rounded.Bluetooth
        AudioRoute.Kind.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
    }

/** Tones for menus ("press 1 for sales"). */
@Composable
private fun TonePanel(phone: PhoneController, close: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding(), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Text(typed, Modifier.height(44.dp).padding(horizontal = 24.dp), style = Type.hero.digits, maxLines = 1, overflow = TextOverflow.StartEllipsis)
        DialPad(offersPlus = false, isSilent = true) {
            typed += it
            phone.send(it)
        }
        Spacer(Modifier.height(4.dp))
        GlassButton(t(R.string.common_done), close)
    }
}

@Composable
private fun TransferPanel(app: MeowerApp, close: () -> Unit) {
    val store by app.store.state.collectAsStateWithLifecycle()
    val lines by app.phone.lines.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val askFirst = store.settings.askBeforeTransfer
    val typed = DialString.clean(query)
    val found = remember(query, store.contacts) { ContactBook.search(query, store.contacts) }
    fun transfer(number: String) {
        if (askFirst) app.phone.consult(number) else app.phone.transfer(number)
        close()
    }
    Screen(
        title = t(R.string.call_transfer), onBack = close,
        leading = { SearchField(query, { query = it }, t(R.string.transfer_prompt), Modifier.weight(20f)) },
    ) {
        item(key = "how") {
            Row(Modifier.padding(bottom = 22.dp).fillMaxWidth().clip(CircleShape).background(palette.card).padding(4.dp)) {
                for ((value, name) in listOf(true to R.string.transfer_askFirst, false to R.string.transfer_now)) {
                    Text(
                        t(name),
                        Modifier.weight(1f).clip(CircleShape).background(if (askFirst == value) palette.accent else Color.Transparent)
                            .clickable { app.store.setAskBeforeTransfer(value) }.semantics { selected = askFirst == value }.padding(vertical = 11.dp),
                        style = Type.headline, color = if (askFirst == value) palette.onAccent else palette.text, textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (typed.isNotEmpty() && store.contacts.none { it.number == typed }) {
            item(key = "typed") {
                Group { ListRow(t(R.string.transfer_toNumber, typed), icon = Icons.AutoMirrored.Rounded.PhoneForwarded, onClick = { transfer(typed) }) }
            }
        }
        group(null, found, { it.id }) { PersonRow(it, lines[it.number], call = { transfer(it.number) }) }
    }
}
