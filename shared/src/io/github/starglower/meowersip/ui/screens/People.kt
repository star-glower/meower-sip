package io.github.starglower.meowersip.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.Contact
import io.github.starglower.meowersip.core.ContactBook
import io.github.starglower.meowersip.core.DialString
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.data.ServerProblem
import io.github.starglower.meowersip.ui.Avatar
import io.github.starglower.meowersip.ui.EmptyState
import io.github.starglower.meowersip.ui.Field
import io.github.starglower.meowersip.ui.Group
import io.github.starglower.meowersip.ui.ListRow
import io.github.starglower.meowersip.ui.LocalWithMicrophone
import io.github.starglower.meowersip.ui.Screen
import io.github.starglower.meowersip.ui.ToggleRow
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.glass.GlassButton
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.glass.glass
import io.github.starglower.meowersip.ui.group
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.solidCard
import io.github.starglower.meowersip.ui.t
import io.github.starglower.meowersip.ui.text
import kotlinx.coroutines.launch

/** The server's directory and the person's own contacts. */
@Composable
fun PeopleScreen(app: MeowerApp) {
    val store by app.store.state.collectAsStateWithLifecycle()
    val lines by app.phone.lines.collectAsStateWithLifecycle()
    val withMicrophone = LocalWithMicrophone.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Contact?>(null) }
    var problem by remember { mutableStateOf<ServerProblem?>(null) }
    var isSyncing by remember { mutableStateOf(false) }
    val found = remember(query, store.contacts) { ContactBook.search(query, store.contacts) }
    val new = { editing = Contact("", "") }
    val sections = listOf(
        t(R.string.people_favorites) to found.filter { it.isFavorite },
        t(R.string.people_directory) to found.filter { it.isSynced && !it.isFavorite },
        t(R.string.people_mine) to found.filter { !it.isSynced && !it.isFavorite },
    )

    PullToRefreshBox(isSyncing, {
        scope.launch {
            isSyncing = true
            problem = app.directory.sync()
            isSyncing = false
        }
    }) {
        Screen(
            title = t(R.string.tab_people),
            leading = { if (store.contacts.isNotEmpty()) SearchField(query, { query = it }, t(R.string.people_search), Modifier.weight(20f)) },
            actions = { GlassIcon(Icons.Rounded.Add, t(R.string.people_add), new) },
        ) {
            val why = problem
            if (why != null) item(key = "problem") { Group { ListRow(t(why.text), icon = Icons.Rounded.Warning, color = palette.orange) } }
            if (store.contacts.isEmpty()) {
                item(key = "empty") {
                    EmptyState(Icons.Rounded.People, t(R.string.people_empty_title), t(R.string.people_empty_message)) {
                        GlassButton(t(R.string.people_add), new, isProminent = true)
                    }
                }
            }
            for ((title, contacts) in sections) {
                group(title, contacts, { it.id }) { contact ->
                    PersonRow(
                        contact, lines[contact.number], call = { withMicrophone { app.phone.place(contact.number) } },
                        star = { app.store.toggleFavorite(contact) },
                        edit = { editing = contact }.takeUnless { contact.isSynced },
                        delete = { app.store.delete(contact) }.takeUnless { contact.isSynced },
                    )
                }
            }
        }
    }

    editing?.let { contact ->
        ContactEditor(contact, { editing = null }) {
            app.store.upsert(it)
            editing = null
        }
    }
}

/** A line of glass to type into, sitting between the buttons at the top. */
@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    Row(
        modifier.glass().heightIn(min = 46.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(21.dp), tint = palette.secondary)
        BasicTextField(
            value, onChange, Modifier.weight(1f).padding(horizontal = 9.dp).semantics { contentDescription = hint },
            textStyle = Type.body.copy(color = palette.text), cursorBrush = SolidColor(palette.accent), singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        ) { field ->
            Box {
                if (value.isEmpty()) Text(hint, color = palette.secondary, maxLines = 1)
                field()
            }
        }
        if (value.isNotEmpty()) {
            IconButton({ onChange("") }, Modifier.size(28.dp)) { Icon(Icons.Rounded.Close, t(R.string.common_delete), Modifier.size(19.dp)) }
        }
    }
}

@Composable
fun PersonRow(
    contact: Contact, line: LineState?, call: () -> Unit,
    star: (() -> Unit)? = null, edit: (() -> Unit)? = null, delete: (() -> Unit)? = null,
) {
    var hasMenu by remember { mutableStateOf(false) }
    // "110 · Busy", or just one of the two.
    val detail = listOfNotNull(contact.number.takeIf { contact.name.isNotEmpty() }, line?.let { t(it.text) }).joinToString(" · ")
    Box {
        ListRow(
            contact.title, detail = detail.ifEmpty { null }, onClick = call,
            onLongClick = if (edit != null) ({ hasMenu = true }) else null,
            leading = { Avatar(contact.name, contact.number, line = line) },
        ) {
            if (star != null) {
                IconButton(star) {
                    Icon(
                        if (contact.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline, t(R.string.people_favorite),
                        tint = if (contact.isFavorite) palette.accent else palette.secondary.copy(alpha = 0.6f),
                    )
                }
            }
        }
        DropdownMenu(hasMenu, { hasMenu = false }, containerColor = palette.solidCard) {
            if (edit != null) DropdownMenuItem({ Text(t(R.string.common_edit)) }, {
                hasMenu = false
                edit()
            })
            if (delete != null) DropdownMenuItem({ Text(t(R.string.common_delete), color = palette.red) }, {
                hasMenu = false
                delete()
            })
        }
    }
}

@Composable
private fun ContactEditor(contact: Contact, close: () -> Unit, save: (Contact) -> Unit) {
    var name by remember { mutableStateOf(contact.name) }
    var number by remember { mutableStateOf(contact.number) }
    var isFavorite by remember { mutableStateOf(contact.isFavorite) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (contact.number.isEmpty()) t(R.string.people_add) else contact.title) },
        text = {
            Column(Modifier.fillMaxWidth().padding(PaddingValues())) {
                Field(t(R.string.contact_name), name, { name = it }, capitalization = KeyboardCapitalization.Words)
                Field(t(R.string.keypad_number), number, { number = it }, keyboard = KeyboardType.Phone)
                ToggleRow(t(R.string.people_favorite), isFavorite) { isFavorite = it }
            }
        },
        confirmButton = {
            TextButton(
                { save(contact.copy(name = name.trim(), number = DialString.clean(number), isFavorite = isFavorite)) },
                enabled = DialString.clean(number).isNotEmpty(),
            ) { Text(t(R.string.common_save)) }
        },
        dismissButton = { TextButton(close) { Text(t(R.string.common_cancel)) } },
        containerColor = palette.solidCard,
    )
}
