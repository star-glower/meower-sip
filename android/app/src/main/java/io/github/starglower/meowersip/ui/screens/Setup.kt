package io.github.starglower.meowersip.ui.screens

import android.app.LocaleManager
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.DialString
import io.github.starglower.meowersip.core.RegistrationProblem
import io.github.starglower.meowersip.core.SetupLink
import io.github.starglower.meowersip.core.SipAccount
import io.github.starglower.meowersip.core.Transport
import io.github.starglower.meowersip.data.ServerProblem
import io.github.starglower.meowersip.data.Store
import io.github.starglower.meowersip.phone.Status
import io.github.starglower.meowersip.ui.Field
import io.github.starglower.meowersip.ui.Frame
import io.github.starglower.meowersip.ui.Group
import io.github.starglower.meowersip.ui.Line
import io.github.starglower.meowersip.ui.ListRow
import io.github.starglower.meowersip.ui.LocalNavigator
import io.github.starglower.meowersip.ui.Page
import io.github.starglower.meowersip.ui.PawMark
import io.github.starglower.meowersip.ui.Screen
import io.github.starglower.meowersip.ui.ToggleRow
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.advice
import io.github.starglower.meowersip.ui.glass.GlassButton
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.solidCard
import io.github.starglower.meowersip.ui.t
import io.github.starglower.meowersip.ui.text
import io.github.starglower.meowersip.ui.title
import io.github.starglower.meowersip.ui.voicemailText
import kotlinx.coroutines.launch

const val PROJECT = "https://github.com/star-glower/meower-sip"

/** Each language is listed under its own name, so these are never translated. null follows the device. */
val languages = listOf(null to null, "en" to "English", "de" to "Deutsch", "ru" to "Русский", "ro" to "Română", "ro-MD" to "Română (Moldova)")

/** The language chosen for this app, which Android also shows in its own settings. */
@Composable
fun rememberLanguage(): Pair<String?, (String?) -> Unit> {
    val manager = LocalContext.current.getSystemService(LocaleManager::class.java)
    val chosen = manager.applicationLocales.takeUnless { it.isEmpty }?.get(0)?.toLanguageTag()
    return chosen to { manager.applicationLocales = if (it == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(it) }
}

@Composable
fun LanguageMenu(isOpen: Boolean, close: () -> Unit) {
    val (chosen, choose) = rememberLanguage()
    DropdownMenu(isOpen, close, containerColor = palette.solidCard) {
        for ((tag, name) in languages) {
            DropdownMenuItem(
                { Text(name ?: t(R.string.settings_language_system), fontWeight = if (tag == chosen) FontWeight.Bold else null) },
                {
                    close()
                    choose(tag)
                },
            )
        }
    }
}

/** First launch. */
@Composable
fun SetupScreen(app: MeowerApp) {
    val nav = LocalNavigator.current
    var isChoosing by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(
            Modifier.align(Alignment.Center).widthIn(max = 440.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PawMark(128.dp)
            Spacer(Modifier.height(26.dp))
            Text("Meower SIP", style = Type.hero)
            Text(t(R.string.setup_welcome), Modifier.padding(top = 8.dp), color = palette.secondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(64.dp))
            Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                GlassButton(t(R.string.setup_scan), { nav.open(Page.Scan) }, Modifier.fillMaxWidth(), Icons.Rounded.QrCodeScanner, isProminent = true)
                GlassButton(t(R.string.setup_connect), { nav.openAccount() }, Modifier.fillMaxWidth())
                GlassButton(t(R.string.setup_demo), {
                    app.store.enterDemo()
                    app.scope.launch { app.phone.connect() }
                }, Modifier.fillMaxWidth())
            }
            Text(t(R.string.settings_emergency), Modifier.padding(top = 22.dp), style = Type.small, color = palette.secondary, textAlign = TextAlign.Center)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(horizontal = 16.dp, vertical = 8.dp)) {
            GlassIcon(Icons.Rounded.Language, t(R.string.settings_language), { isChoosing = true })
            LanguageMenu(isChoosing) { isChoosing = false }
        }
    }
}

/** What is typed into the account screen. Kept out of Android's saved state, because of the password. */
class AccountForm(store: Store, val link: SetupLink?) {
    private val saved = link?.account ?: store.now.account.takeUnless { store.now.isDemo } ?: SipAccount()
    var server by mutableStateOf(saved.server)
    var username by mutableStateOf(saved.username)
    var password by mutableStateOf(link?.password ?: store.password.takeIf { saved.server.isNotEmpty() }.orEmpty())
    var transport by mutableStateOf(saved.transport)
    var port by mutableStateOf(saved.port?.toString().orEmpty())
    var authUsername by mutableStateOf(saved.authUsername)
    var requireEncryptedAudio by mutableStateOf(saved.requireEncryptedAudio)
    var verifyCertificate by mutableStateOf(saved.verifyCertificate)
    var voicemailNumber by mutableStateOf(saved.voicemailNumber)
    var isAdvanced by mutableStateOf(false)

    /** null while something is missing or cannot be right. */
    val account: SipAccount?
        get() {
            val (host, pastedPort) = SipAccount.parseServer(server) ?: return null
            val login = authUsername.trim()
            if (!SipAccount.isValidUsername(username.trim()) || login.isNotEmpty() && !SipAccount.isValidUsername(login)) return null
            val typedPort = SipAccount.validPort(port.trim())
            if (port.isNotBlank() && typedPort == null) return null
            return SipAccount(
                host, typedPort ?: pastedPort, username.trim(), login, transport, requireEncryptedAudio, verifyCertificate,
                DialString.clean(voicemailNumber),
            )
        }

    fun apply(changed: SipAccount) {
        transport = changed.transport
        port = changed.port?.toString().orEmpty()
        verifyCertificate = changed.verifyCertificate
    }
}

/** Enter or change the extension. "Connect" tries it for real before anything is saved. */
@Composable
fun AccountScreen(app: MeowerApp, form: AccountForm) {
    val nav = LocalNavigator.current
    val saved = remember { app.store.now.takeUnless { it.isDemo }?.account?.username }
    Screen(
        title = t(R.string.account_title),
        onBack = {
            nav.back()
            // Back from a trial that did not work: return to the saved account.
            if (app.phone.status.value != Status.Ready) app.scope.launch { app.phone.connect() }
        },
        bottom = {
            GlassButton(
                t(R.string.account_connect), { form.account?.let { nav.open(Page.Check(it, form.password, form.link)) } }, Modifier.fillMaxWidth(),
                isProminent = true, enabled = form.account != null && form.password.isNotEmpty(),
            )
        },
    ) {
        item {
            val hint = when {
                form.link == null -> t(R.string.account_hint)
                saved != null -> t(R.string.account_replaces, saved)
                else -> null
            }
            Group(if (form.link != null) t(R.string.account_fromCode) else null, hint) {
                Spacer(Modifier.height(8.dp))
                Field(t(R.string.account_server), form.server, { form.server = it }, "pbx.example.org", KeyboardType.Uri)
                Field(t(R.string.account_extension), form.username, { form.username = it }, "110", KeyboardType.Ascii)
                Field(t(R.string.account_password), form.password, { form.password = it }, isSecret = true)
                Spacer(Modifier.height(8.dp))
            }
        }
        item {
            Group(
                t(R.string.account_security),
                t(if (form.transport == Transport.TLS) R.string.account_security_tlsHint else R.string.account_security_clearHint),
            ) {
                Transport.entries.forEachIndexed { index, transport ->
                    if (index > 0) Line()
                    ListRow(if (transport == Transport.TLS) t(R.string.account_security_tls) else transport.name, onClick = { form.transport = transport }) {
                        if (form.transport == transport) Icon(Icons.Rounded.CheckCircle, null, tint = palette.accent)
                    }
                }
            }
        }
        item {
            Group {
                ToggleRow(t(R.string.account_advanced), form.isAdvanced) { form.isAdvanced = it }
                if (form.isAdvanced) {
                    Line()
                    Spacer(Modifier.height(8.dp))
                    Field(t(R.string.account_port), form.port, { form.port = it }, form.transport.defaultPort.toString(), KeyboardType.Number)
                    Field(t(R.string.account_authUsername), form.authUsername, { form.authUsername = it }, form.username, KeyboardType.Ascii)
                    Field(t(R.string.account_voicemailNumber), form.voicemailNumber, { form.voicemailNumber = it }, "*97", KeyboardType.Phone)
                    if (form.transport == Transport.TLS) {
                        ToggleRow(t(R.string.account_requireEncryptedAudio), form.requireEncryptedAudio) { form.requireEncryptedAudio = it }
                        ToggleRow(t(R.string.account_verifyCertificate), form.verifyCertificate) { form.verifyCertificate = it }
                    }
                }
            }
        }
    }
}

/** Registers with the server and, if that fails, offers the likely fix. */
@Composable
fun CheckScreen(app: MeowerApp, page: Page.Check) {
    val nav = LocalNavigator.current
    val store by app.store.state.collectAsStateWithLifecycle()
    var problem by remember { mutableStateOf<RegistrationProblem?>(null) }
    var isChecking by remember { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    val account = page.account
    val form = nav.pages.filterIsInstance<Page.Account>().lastOrNull()?.form

    LaunchedEffect(attempt) {
        if (!isChecking) return@LaunchedEffect
        problem = app.phone.check(account, page.password)
        if (problem == null) {
            app.store.save(account, page.password)
            page.link?.let { useFeatures(app, it) }
        }
        isChecking = false
    }
    fun retry(changed: SipAccount) {
        form?.apply(changed)
        nav.back()
        nav.open(page.copy(account = changed))
    }

    Frame(onBack = { nav.back() }.takeUnless { !isChecking && problem == null }) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 24.dp, vertical = 56.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val why = problem
            when {
                isChecking -> CircularProgressIndicator(Modifier.size(64.dp), color = palette.accent, strokeWidth = 5.dp)
                why == null -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(80.dp), tint = palette.green)
                else -> Icon(Icons.Rounded.Warning, null, Modifier.size(72.dp), tint = palette.orange)
            }
            Text(
                if (isChecking) t(R.string.check_running) else if (why == null) t(R.string.check_success) else t(why.title),
                Modifier.padding(top = 8.dp), style = Type.title, textAlign = TextAlign.Center,
            )
            Text(
                if (isChecking) t(R.string.check_runningHint) else if (why == null) t(R.string.check_successHint, account.username) else t(why.advice),
                color = palette.secondary, textAlign = TextAlign.Center,
            )
            if (!isChecking && why != null && app.phone.lastRegistrationError.isNotEmpty()) {
                Text(app.phone.lastRegistrationError, style = Type.small.copy(fontFamily = FontFamily.Monospace), color = palette.secondary)
            }
            Spacer(Modifier.height(28.dp))
            if (isChecking) return@Column
            val wide = Modifier.widthIn(max = 420.dp).fillMaxWidth()
            if (why == null) {
                if (store.settings.directoryAddress.isEmpty() && page.link == null) {
                    GlassButton(t(R.string.check_addDirectory), { nav.open(Page.Directory(isSetup = true)) }, wide)
                }
                GlassButton(t(R.string.common_done), { nav.home() }, wide, isProminent = true)
            } else {
                if (why == RegistrationProblem.CERTIFICATE && account.verifyCertificate) {
                    GlassButton(t(R.string.check_trustAnyway), { retry(account.copy(verifyCertificate = false)) }, wide)
                }
                if (account.transport == Transport.TLS && (why == RegistrationProblem.UNREACHABLE || why == RegistrationProblem.TIMEOUT)) {
                    GlassButton(t(R.string.check_useUDP), { retry(account.copy(transport = Transport.UDP, port = null)) }, wide)
                }
                GlassButton(t(R.string.check_retry), {
                    isChecking = true
                    attempt++
                }, wide)
                GlassButton(t(R.string.check_edit), { nav.back() }, wide, isProminent = true)
            }
        }
    }
}

/** The code says which server features are on for this extension; anything older is out of date. */
private fun useFeatures(app: MeowerApp, link: SetupLink) {
    if (link.directoryKey != null) {
        app.store.saveDirectory(link.account.server, link.directoryKey)
        app.scope.launch { app.directory.sync() }
    } else {
        app.store.removeDirectory()
    }
    if (link.voicemailKey != null) app.store.saveVoicemail(link.account.server, link.voicemailKey) else app.store.removeVoicemail()
}

/** Address and access key of one of the server scripts. */
@Composable
private fun ServerForm(
    title: String, hint: String, anchor: String, button: String, startAddress: String, startKey: String,
    problemText: String?, connect: suspend (String, String) -> Unit, more: (@Composable () -> Unit)? = null,
) {
    val nav = LocalNavigator.current
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(startAddress) }
    var key by remember { mutableStateOf(startKey) }
    var isBusy by remember { mutableStateOf(false) }
    Screen(title = title, onBack = { nav.back() }, bottom = {
        GlassButton(button, {
            scope.launch {
                isBusy = true
                connect(address.trim(), key.trim())
                isBusy = false
            }
        }, Modifier.fillMaxWidth(), isProminent = true, isBusy = isBusy, enabled = address.isNotBlank() && key.isNotBlank())
        more?.invoke()
    }) {
        if (problemText != null) item { Group { ListRow(problemText, icon = Icons.Rounded.Warning, color = palette.orange) } }
        item {
            Group(hint = hint) {
                Spacer(Modifier.height(8.dp))
                Field(t(R.string.directory_address), address, { address = it }, "pbx.example.org", KeyboardType.Uri)
                Field(t(R.string.directory_token), key, { key = it }, isSecret = true)
                Spacer(Modifier.height(8.dp))
            }
        }
        item { Group { ListRow(t(R.string.directory_guide), color = palette.accent, opens = true, onClick = { links.openUri("$PROJECT/blob/main/README.md$anchor") }) } }
    }
}

/** Where to read the extension list from. */
@Composable
fun DirectoryScreen(app: MeowerApp, isSetup: Boolean) {
    val nav = LocalNavigator.current
    val state = remember { app.store.now }
    var problem by remember { mutableStateOf<ServerProblem?>(null) }
    val done = { if (isSetup) nav.home() else nav.back() }
    ServerForm(
        t(R.string.directory_title), t(R.string.directory_hint), "#company-directory", t(R.string.directory_sync),
        state.settings.directoryAddress.ifEmpty { state.account?.server.orEmpty() }, remember { app.store.directoryToken.orEmpty() },
        problem?.let { t(it.text) },
        connect = { address, key ->
            app.store.saveDirectory(address, key)
            problem = app.directory.sync()
            if (problem == null) done()
        },
    ) { if (isSetup) GlassButton(t(R.string.directory_skip), done, Modifier.fillMaxWidth()) }
}

/** Where to read the messages from. */
@Composable
fun VoicemailSetupScreen(app: MeowerApp) {
    val nav = LocalNavigator.current
    val state = remember { app.store.now }
    val box by app.voicemail.state.collectAsStateWithLifecycle()
    var hasTried by remember { mutableStateOf(state.settings.voicemailAddress.isNotEmpty()) }
    ServerForm(
        t(R.string.voicemail_setup_title), t(R.string.voicemail_setup_hint), "#voicemail-list", t(R.string.voicemail_setup_save),
        state.settings.run { voicemailAddress.ifEmpty { directoryAddress } }.ifEmpty { state.account?.server.orEmpty() },
        remember { app.store.voicemailToken.orEmpty() }, box.problem?.takeIf { hasTried }?.let { t(it.voicemailText) },
        connect = { address, key ->
            app.store.saveVoicemail(address, key)
            app.voicemail.refresh()
            hasTried = true
            if (app.voicemail.state.value.problem == null) nav.back()
        },
    ) {
        if (state.settings.voicemailAddress.isNotEmpty()) {
            GlassButton(t(R.string.voicemail_setup_remove), {
                app.store.removeVoicemail()
                nav.back()
            }, Modifier.fillMaxWidth())
        }
    }
}
