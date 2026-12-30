package io.github.starglower.meowersip.ui.screens

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ContactSupport
import androidx.compose.material.icons.automirrored.rounded.PhoneCallback
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starglower.meowersip.BuildConfig
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.CallPurpose
import io.github.starglower.meowersip.core.reflowLicense
import io.github.starglower.meowersip.ui.Group
import io.github.starglower.meowersip.ui.Line
import io.github.starglower.meowersip.ui.ListRow
import io.github.starglower.meowersip.ui.LocalNavigator
import io.github.starglower.meowersip.ui.Page
import io.github.starglower.meowersip.ui.PawMark
import io.github.starglower.meowersip.ui.Reachability
import io.github.starglower.meowersip.ui.Screen
import io.github.starglower.meowersip.ui.StatusPill
import io.github.starglower.meowersip.ui.ToggleRow
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.ago
import io.github.starglower.meowersip.ui.digits
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.solidCard
import io.github.starglower.meowersip.ui.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

private val appearances = listOf(
    UiModeManager.MODE_NIGHT_AUTO to R.string.settings_appearance_system,
    UiModeManager.MODE_NIGHT_NO to R.string.settings_appearance_light,
    UiModeManager.MODE_NIGHT_YES to R.string.settings_appearance_dark,
)

@Composable
fun SettingsScreen(app: MeowerApp) {
    val store by app.store.state.collectAsStateWithLifecycle()
    val status by app.phone.status.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val links = LocalUriHandler.current
    var isRemoving by remember { mutableStateOf(false) }

    Screen(title = t(R.string.tab_settings)) {
        if (store.isDemo) {
            item { DemoGroup(app) }
        } else {
            item { Reachability(store.settings.stayReachable) }
            item {
                Group(t(R.string.settings_account)) {
                    ListRow(t(R.string.account_extension)) { Value(store.account?.username.orEmpty()) }
                    Line()
                    ListRow(t(R.string.account_server)) { Value(store.account?.server.orEmpty()) }
                    Line()
                    ListRow(t(R.string.settings_status)) { StatusPill(status, false, store.account?.username.orEmpty(), isGlass = false) }
                    Line()
                    ListRow(t(R.string.settings_editAccount), color = palette.accent, onClick = { nav.openAccount() })
                    Line()
                    ListRow(t(R.string.setup_scan), color = palette.accent, onClick = { nav.open(Page.Scan) })
                }
            }
            item {
                Group {
                    ToggleRow(t(R.string.reach_title), store.settings.stayReachable, t(R.string.reach_hint)) { app.store.setStayReachable(it) }
                }
            }
            item {
                Group(t(R.string.directory_title)) {
                    if (store.settings.directoryAddress.isEmpty()) {
                        ListRow(t(R.string.check_addDirectory), color = palette.accent, onClick = { nav.open(Page.Directory(isSetup = false)) })
                    } else {
                        store.settings.lastSync?.let {
                            ListRow(t(R.string.directory_updated)) { Value(ago(it)) }
                            Line()
                        }
                        ListRow(t(R.string.common_edit), color = palette.accent, onClick = { nav.open(Page.Directory(isSetup = false)) })
                        Line()
                        ListRow(t(R.string.directory_remove), color = palette.red, onClick = app.store::removeDirectory)
                    }
                }
            }
        }
        item {
            // Without "ring when the app is closed": on Android, "Stay reachable" does that by itself.
            val guides = listOf(
                Triple(R.string.settings_guide_page, Icons.Rounded.ToggleOn, "#the-freepbx-page"),
                Triple(R.string.live_title, Icons.Rounded.GraphicEq, "#live-voicemail"),
                Triple(R.string.settings_guide_screening, Icons.AutoMirrored.Rounded.ContactSupport, "#ask-reason-for-calling"),
                Triple(R.string.voicemail_setup_title, Icons.Rounded.Voicemail, "#voicemail-list"),
                Triple(R.string.directory_title, Icons.Rounded.People, "#company-directory"),
            )
            Group(t(R.string.settings_server), t(R.string.settings_server_hint)) {
                guides.forEachIndexed { index, (title, icon, anchor) ->
                    if (index > 0) Line()
                    ListRow(t(title), icon = icon, opens = true, onClick = { links.openUri("$PROJECT/blob/main/README.md$anchor") })
                }
            }
        }
        item {
            Group {
                LanguageRow()
                Line()
                AppearanceRow()
            }
        }
        item {
            Group(t(R.string.settings_about), t(R.string.settings_emergency)) {
                ListRow(t(R.string.about_title), opens = true, onClick = { nav.open(Page.About) })
                Line()
                ListRow(t(R.string.settings_diagnostics), opens = true, onClick = { nav.open(Page.Diagnostics) })
                Line()
                ListRow(t(R.string.settings_version)) { Value(version) }
            }
        }
        if (!store.isDemo) {
            item { Group(hint = t(R.string.settings_removeHint)) { ListRow(t(R.string.settings_remove), color = palette.red, onClick = { isRemoving = true }) } }
        }
    }

    if (isRemoving) {
        AlertDialog(
            onDismissRequest = { isRemoving = false },
            title = { Text(t(R.string.settings_remove)) },
            text = { Text(t(R.string.settings_removeHint)) },
            confirmButton = {
                TextButton({
                    isRemoving = false
                    app.scope.launch {
                        app.phone.disconnect()
                        app.store.removeAccount()
                    }
                }) { Text(t(R.string.settings_remove), color = palette.red) }
            },
            dismissButton = { TextButton({ isRemoving = false }) { Text(t(R.string.common_cancel)) } },
            containerColor = palette.solidCard,
        )
    }
}

@Composable
private fun Value(text: String) = Text(text, style = Type.body.digits, color = palette.secondary, textAlign = TextAlign.End)

@Composable
private fun DemoGroup(app: MeowerApp) = Group(t(R.string.status_demo), t(R.string.demo_hint)) {
    ListRow(t(R.string.demo_incoming), icon = Icons.AutoMirrored.Rounded.PhoneCallback, onClick = { app.phone.simulateIncoming() })
    Line()
    ListRow(t(R.string.demo_screened), icon = Icons.AutoMirrored.Rounded.ContactSupport, onClick = { app.phone.simulateIncoming(CallPurpose.SCREENING) })
    Line()
    ListRow(t(R.string.demo_live), icon = Icons.Rounded.GraphicEq, onClick = { app.phone.simulateIncoming(CallPurpose.LIVE_VOICEMAIL) })
    Line()
    ListRow(t(R.string.demo_leave), color = palette.red, onClick = {
        app.scope.launch {
            app.phone.disconnect()
            app.store.leaveDemo()
            app.phone.connect()
        }
    })
}

@Composable
private fun LanguageRow() {
    var isOpen by remember { mutableStateOf(false) }
    val (chosen, _) = rememberLanguage()
    Box {
        ListRow(t(R.string.settings_language), onClick = { isOpen = true }) {
            Value(languages.firstOrNull { it.first == chosen }?.second ?: t(R.string.settings_language_system))
            Box { LanguageMenu(isOpen) { isOpen = false } }
        }
    }
}

@Composable
private fun AppearanceRow() {
    val context = LocalContext.current
    // Android remembers the choice but does not tell, so it is noted here as well.
    val notes = remember { context.getSharedPreferences("look", Context.MODE_PRIVATE) }
    var chosen by remember { mutableIntStateOf(notes.getInt("night", UiModeManager.MODE_NIGHT_AUTO)) }
    var isOpen by remember { mutableStateOf(false) }
    ListRow(t(R.string.settings_appearance), onClick = { isOpen = true }) {
        Value(t(appearances.first { it.first == chosen }.second))
        Box {
            DropdownMenu(isOpen, { isOpen = false }, containerColor = palette.solidCard) {
                for ((mode, name) in appearances) {
                    DropdownMenuItem({ Text(t(name), fontWeight = if (mode == chosen) FontWeight.Bold else null) }, {
                        isOpen = false
                        chosen = mode
                        notes.edit { putInt("night", mode) }
                        context.getSystemService(UiModeManager::class.java).setApplicationNightMode(mode)
                    })
                }
            }
        }
    }
}

/** What the engine said, with secrets removed, for finding out why something failed. */
@Composable
fun DiagnosticsScreen(app: MeowerApp) {
    val nav = LocalNavigator.current
    val lines by app.diagnostics.lines.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val state = rememberLazyListState()
    LaunchedEffect(Unit) { state.scrollToItem(lines.size) }
    Screen(
        header = t(R.string.settings_diagnostics), onBack = { nav.back() }, state = state,
        actions = {
            GlassIcon(Icons.Rounded.Share, t(R.string.common_share), {
                val report = app.diagnostics.report(app.store.now.account?.transport?.id ?: "-")
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), null))
            })
            GlassIcon(Icons.Rounded.Delete, t(R.string.calls_clear), app.diagnostics::clear)
        },
    ) {
        items(lines) { Text(it, Modifier.padding(vertical = 2.dp), style = Type.tiny.copy(fontFamily = FontFamily.Monospace)) }
    }
}

private class Component(val name: String, val role: Int, val licence: String, val file: String)

private val components = listOf(
    Component("baresip", R.string.about_role_sip, "BSD-3-Clause", "license-baresip"),
    Component("libre", R.string.about_role_network, "BSD-3-Clause", "license-libre"),
    Component("OpenSSL", R.string.about_role_encryption, "Apache-2.0", "license-openssl"),
    Component("Opus", R.string.about_role_opus, "BSD-3-Clause", "license-opus"),
    Component("libg722", R.string.about_role_g722, "BSD-2-Clause", "license-libg722"),
    Component("Mozilla CA", R.string.about_role_certificates, "MPL-2.0", "license-certificates"),
    Component("Backdrop & Shapes (Kyant)", R.string.about_role_glass, "Apache-2.0", "license-openssl"),
    Component("AndroidX, Jetpack Compose", R.string.about_role_interface, "Apache-2.0", "license-openssl"),
    Component("Kotlin, kotlinx", R.string.about_role_kotlin, "Apache-2.0", "license-openssl"),
    Component("ZXing", R.string.about_role_codes, "Apache-2.0", "license-openssl"),
)

/** Who made the app, and the software inside it with the licences it asks us to show. */
@Composable
fun AboutScreen() {
    val nav = LocalNavigator.current
    val links = LocalUriHandler.current
    Screen(header = t(R.string.about_title), onBack = { nav.back() }) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(bottom = 28.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
            ) {
                PawMark(84.dp, isRinging = false)
                Text("Meower SIP", style = Type.title)
                Text("${t(R.string.settings_version)} $version", style = Type.small.digits, color = palette.secondary)
                Text(t(R.string.about_tagline), textAlign = TextAlign.Center)
                Text(t(R.string.about_privacy), style = Type.small, color = palette.secondary, textAlign = TextAlign.Center)
            }
        }
        item {
            Group(t(R.string.about_madeBy)) {
                ListRow("star-glower", detail = t(R.string.about_creator), opens = true, onClick = { links.openUri("https://github.com/star-glower") }, leading = {
                    Image(painterResource(R.drawable.creator), null, Modifier.size(44.dp).clip(CircleShape))
                })
            }
        }
        item {
            Group(t(R.string.about_project)) {
                ListRow(t(R.string.settings_source), icon = Icons.Rounded.Code, opens = true, onClick = { links.openUri(PROJECT) })
                Line()
                ListRow(t(R.string.about_report), icon = Icons.Rounded.BugReport, opens = true, onClick = { links.openUri("$PROJECT/issues") })
                Line()
                ListRow(t(R.string.about_licence), icon = Icons.Rounded.Description, opens = true, onClick = { nav.open(Page.Licence("Meower SIP", "license-meower")) }) {
                    Value("Apache-2.0")
                }
            }
        }
        item {
            Group(t(R.string.about_builtWith), t(R.string.about_footer)) {
                components.forEachIndexed { index, component ->
                    if (index > 0) Line()
                    ListRow(component.name, detail = t(component.role), opens = true, onClick = { nav.open(Page.Licence(component.name, component.file)) }) {
                        Text(component.licence, style = Type.small, color = palette.secondary)
                    }
                }
            }
        }
    }
}

/** One licence, in the original English as it has to be. */
@Composable
fun LicenceScreen(name: String, file: String) {
    val nav = LocalNavigator.current
    val assets = LocalContext.current.assets
    val text by produceState("", file) {
        value = withContext(Dispatchers.IO) { reflowLicense(assets.open("$file.txt").bufferedReader().use { it.readText() }) }
    }
    Screen(header = name, onBack = { nav.back() }) {
        item { SelectionContainer { Text(text, style = Type.small) } }
    }
}
