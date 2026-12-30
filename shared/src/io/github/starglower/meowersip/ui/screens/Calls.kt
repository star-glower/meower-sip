package io.github.starglower.meowersip.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.CallRecord
import io.github.starglower.meowersip.core.Contact
import io.github.starglower.meowersip.core.ContactBook
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.core.durationText
import io.github.starglower.meowersip.phone.Status
import io.github.starglower.meowersip.ui.Avatar
import io.github.starglower.meowersip.ui.EmptyState
import io.github.starglower.meowersip.ui.Group
import io.github.starglower.meowersip.ui.GroupTitle
import io.github.starglower.meowersip.ui.Line
import io.github.starglower.meowersip.ui.ListRow
import io.github.starglower.meowersip.ui.LocalRoom
import io.github.starglower.meowersip.ui.LocalWithMicrophone
import io.github.starglower.meowersip.ui.Reachability
import io.github.starglower.meowersip.ui.Room
import io.github.starglower.meowersip.ui.Screen
import io.github.starglower.meowersip.ui.StatusPill
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.advice
import io.github.starglower.meowersip.ui.ago
import io.github.starglower.meowersip.ui.digits
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.glass.hover
import io.github.starglower.meowersip.ui.group
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.rememberTextClipboard
import io.github.starglower.meowersip.ui.solidCard
import io.github.starglower.meowersip.ui.t
import io.github.starglower.meowersip.ui.text
import io.github.starglower.meowersip.ui.title
import kotlinx.coroutines.launch

/** Favourites on top, then recent calls: opening the app and one tap makes a call. */
@Composable
fun CallsScreen(app: MeowerApp) {
    // A tablet has room for the keypad next to the calls, like a desk phone.
    if (LocalRoom.current != Room.WIDE) {
        CallList(app)
        return
    }
    Row {
        Box(Modifier.weight(1f)) { CallList(app) }
        Dialer(app, Modifier.width(400.dp).padding(end = 16.dp))
    }
}

@Composable
private fun CallList(app: MeowerApp) {
    val store by app.store.state.collectAsStateWithLifecycle()
    val status by app.phone.status.collectAsStateWithLifecycle()
    val lines by app.phone.lines.collectAsStateWithLifecycle()
    val recent = t(R.string.calls_recent)
    val withMicrophone = LocalWithMicrophone.current
    val scope = rememberCoroutineScope()
    val favorites = remember(store.contacts) { ContactBook.sorted(store.contacts.filter { it.isFavorite }) }
    var isClearing by remember { mutableStateOf(false) }
    val problem = (status as? Status.Failed)?.problem

    Screen(
        title = t(R.string.tab_calls),
        leading = { StatusPill(status, store.isDemo, store.account?.username.orEmpty()) },
        actions = {
            if (store.history.isNotEmpty()) GlassIcon(Icons.Rounded.Delete, t(R.string.calls_clear), { isClearing = true })
        },
    ) {
        if (problem != null) {
            item(key = "problem") {
                Group {
                    ListRow(t(problem.title), detail = t(problem.advice), icon = Icons.Rounded.Warning, color = palette.orange)
                    Line()
                    ListRow(t(R.string.check_retry), color = palette.accent, onClick = { scope.launch { app.phone.connect() } })
                }
            }
        }
        if (!store.isDemo) item(key = "reach") { Reachability(store.settings.stayReachable) }
        if (favorites.isNotEmpty()) {
            item(key = "favorites") {
                Column(Modifier.padding(bottom = 26.dp)) {
                    GroupTitle(t(R.string.people_favorites))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        favorites.forEach { contact ->
                            Favorite(contact, lines[contact.number]) { withMicrophone { app.phone.place(contact.number) } }
                        }
                    }
                }
            }
        }
        group(recent, store.history, { it.id }) { record ->
            HistoryRow(
                record, app.store.name(record.number) ?: record.name, lines[record.number],
                call = { withMicrophone { app.phone.place(record.number) } }, delete = { app.store.delete(record) },
            )
        }
        if (store.history.isEmpty() && favorites.isEmpty() && problem == null) {
            item(key = "empty") { EmptyState(Icons.Rounded.Call, t(R.string.calls_empty_title), t(R.string.calls_empty_message)) }
        }
        if (!store.settings.stayReachable && !store.isDemo) {
            item(key = "hint") { Text(t(R.string.calls_openOnly), Modifier.padding(horizontal = 16.dp), style = Type.small, color = palette.secondary) }
        }
    }

    if (isClearing) {
        AlertDialog(
            onDismissRequest = { isClearing = false },
            title = { Text(t(R.string.calls_clear) + "?") },
            confirmButton = {
                TextButton({
                    app.store.clearHistory()
                    isClearing = false
                }) { Text(t(R.string.calls_clear), color = palette.red) }
            },
            dismissButton = { TextButton({ isClearing = false }) { Text(t(R.string.common_cancel)) } },
            containerColor = palette.solidCard,
        )
    }
}

@Composable
private fun Favorite(contact: Contact, line: LineState?, call: () -> Unit) {
    val label = listOfNotNull(t(R.string.keypad_call), contact.title, line?.let { t(it.text) }).joinToString(" ")
    Column(
        Modifier.width(76.dp).hover(RoundedCornerShape(22.dp)).clickable(interactionSource = null, indication = null, role = Role.Button, onClick = call)
            .semantics(mergeDescendants = true) { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Avatar(contact.name, contact.number, 62.dp, line)
        Text(contact.title.substringBefore(' '), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HistoryRow(record: CallRecord, name: String?, line: LineState?, call: () -> Unit, delete: () -> Unit) {
    var hasMenu by remember { mutableStateOf(false) }
    val clipboard = rememberTextClipboard()
    val scope = rememberCoroutineScope()
    val isMissed = record.outcome == CallRecord.Outcome.MISSED
    val outcome = when (record.outcome) {
        CallRecord.Outcome.ANSWERED -> durationText(record.seconds)
        CallRecord.Outcome.MISSED -> t(R.string.calls_missed)
        CallRecord.Outcome.DECLINED -> t(R.string.calls_declined)
        CallRecord.Outcome.UNANSWERED -> t(R.string.calls_unanswered)
        CallRecord.Outcome.FAILED -> t(R.string.calls_failed)
    }
    Box {
        ListRow(
            title = "", onClick = call, onLongClick = { hasMenu = true },
            leading = { Avatar(name, record.number, line = line) },
            body = {
                Text(
                    name ?: record.number, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (isMissed) palette.red else palette.text,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        if (record.direction == CallRecord.Direction.INCOMING) Icons.AutoMirrored.Rounded.CallReceived
                        else Icons.AutoMirrored.Rounded.CallMade,
                        null, Modifier.size(14.dp), tint = palette.secondary,
                    )
                    Text(
                        "${record.number} · $outcome", style = Type.small.digits, color = palette.secondary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            trailing = { Text(ago(record.date), style = Type.small, color = palette.secondary) },
        )
        DropdownMenu(hasMenu, { hasMenu = false }, containerColor = palette.solidCard) {
            DropdownMenuItem({ Text(t(R.string.common_copy)) }, {
                hasMenu = false
                scope.launch { clipboard.copy(record.number) }
            })
            DropdownMenuItem({ Text(t(R.string.common_delete), color = palette.red) }, {
                hasMenu = false
                delete()
            })
        }
    }
}
