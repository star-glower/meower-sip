package io.github.starglower.meowersip

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.runtime.collectAsState
import io.github.starglower.meowersip.core.SetupLink
import io.github.starglower.meowersip.engine.DesktopAudio
import io.github.starglower.meowersip.engine.SipEngine
import io.github.starglower.meowersip.phone.ActiveCall
import io.github.starglower.meowersip.system.Device
import io.github.starglower.meowersip.system.Links
import io.github.starglower.meowersip.system.LoginItem
import io.github.starglower.meowersip.system.Os
import io.github.starglower.meowersip.system.SingleInstance
import io.github.starglower.meowersip.ui.App
import io.github.starglower.meowersip.ui.Appearance
import io.github.starglower.meowersip.ui.CallPopup
import io.github.starglower.meowersip.ui.KeyAction
import io.github.starglower.meowersip.ui.Keyboard
import io.github.starglower.meowersip.ui.LocalEnter
import io.github.starglower.meowersip.ui.LocalEscape
import io.github.starglower.meowersip.ui.LocalMessages
import io.github.starglower.meowersip.ui.LocalNavigator
import io.github.starglower.meowersip.ui.LocalPreferences
import io.github.starglower.meowersip.ui.LocalTexts
import io.github.starglower.meowersip.ui.LocalWithMicrophone
import io.github.starglower.meowersip.ui.Messages
import io.github.starglower.meowersip.ui.MeowerTheme
import io.github.starglower.meowersip.ui.Palette
import io.github.starglower.meowersip.ui.Texts
import io.github.starglower.meowersip.ui.bundledPicture
import io.github.starglower.meowersip.ui.palette
import io.github.starglower.meowersip.ui.solidCard
import io.github.starglower.meowersip.ui.t
import java.awt.Desktop
import java.net.URLDecoder
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Links to open, from this start or a later one. An empty one only asks for the window. */
private val requests = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 8)

fun main(args: Array<String>) {
    val link = args.firstOrNull { !it.startsWith("--") }.orEmpty()
    val demo = Demo.from(args)
    if (demo == null && !SingleInstance.claim(link) { requests.tryEmit(it) }) return

    // On a Mac, links do not come as arguments.
    runCatching { Desktop.getDesktop().setOpenURIHandler { requests.tryEmit(it.uri.toString()) } }
    if (demo == null) thread(isDaemon = true) { runCatching { Links.register() } }
    if (link.isNotEmpty()) requests.tryEmit(link)

    // Also when the computer shuts down. It does not wait forever for a server that is not there.
    Runtime.getRuntime().addShutdownHook(Thread { thread(isDaemon = true) { SipEngine.shutDown() }.join(4_000) })

    application(exitProcessOnExit = false) {
        val app = remember { MeowerApp().also { app -> if (demo != null) demo.start(app) else app.scope.launch { app.phone.connect() } } }
        Meower(app, startsQuietly = LoginItem.QUIET in args)
    }
    exitProcess(0)
}

private fun open(app: MeowerApp, link: String) {
    when {
        link.startsWith("meower:", ignoreCase = true) -> SetupLink.parse(link)?.let(app.navigator::openAccount)
        // A number from another app is only filled in.
        link.isNotEmpty() && app.store.now.isSetUp ->
            app.navigator.dial(runCatching { URLDecoder.decode(link.replace("+", "%2B"), "UTF-8") }.getOrDefault(link))
    }
}

@androidx.compose.runtime.Composable
private fun ApplicationScope.Meower(app: MeowerApp, startsQuietly: Boolean) {
    val look by app.preferences.state.collectAsState()
    val store by app.store.state.collectAsState()
    val status by app.phone.status.collectAsState()
    val call by app.phone.call.collectAsState()
    val texts = remember(look.language) { Texts.of(look.language) }
    var isOpen by remember { mutableStateOf(!startsQuietly || !store.isSetUp) }
    var isFocused by remember { mutableStateOf(false) }
    /** Changes whenever the window should come to the front. */
    var wanted by remember { mutableStateOf(0) }
    val state = rememberWindowState(size = DpSize(look.width.dp, look.height.dp), position = androidx.compose.ui.window.WindowPosition(Alignment.Center))
    val icon = remember { bundledPicture("meower.png") }
    val tray = rememberTrayState()
    val scope = rememberCoroutineScope()

    fun show() {
        isOpen = true
        state.isMinimized = false
        wanted++
    }

    fun close() {
        val stays = store.isSetUp && !store.isDemo && store.settings.stayReachable
        when {
            !stays -> exitApplication()
            isTraySupported -> isOpen = false
            // Without a place next to the clock, the window is the only way back.
            else -> state.isMinimized = true
        }
    }

    LaunchedEffect(Unit) {
        requests.collect {
            open(app, it)
            show()
        }
    }
    LaunchedEffect(Unit) {
        app.platform.missed.collect { missed ->
            if (isTraySupported) tray.sendNotification(Notification(missed.title, texts[R.string.calls_missed]))
        }
    }

    CompositionLocalProvider(
        LocalTexts provides texts, LocalPreferences provides app.preferences, LocalNavigator provides app.navigator,
        LocalWithMicrophone provides { it() },
    ) {
        if (isTraySupported) {
            val extension = store.account?.username.orEmpty()
            Tray(icon, tray, if (store.isSetUp) "Meower SIP · $extension" else "Meower SIP", onAction = ::show) {
                Item(if (status == io.github.starglower.meowersip.phone.Status.Ready) t(R.string.status_ready, extension) else t(R.string.status_off), enabled = false) {}
                Separator()
                Item(t(R.string.desktop_open), onClick = ::show)
                Item(t(R.string.desktop_quit), onClick = ::exitApplication)
            }
        }

        val escape = remember { KeyAction() }
        val enter = remember { KeyAction() }
        val keyboard = remember { Keyboard(app, escape, enter) }
        Window(
            onCloseRequest = ::close, state = state, visible = isOpen, title = "Meower SIP", icon = icon, onKeyEvent = keyboard::handle,
        ) {
            val isDark = when (look.appearance) {
                Appearance.SYSTEM -> isSystemInDarkTheme()
                Appearance.LIGHT -> false
                Appearance.DARK -> true
            }
            val colors = if (isDark) Palette.dark else Palette.light
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(380, 620) }
            LaunchedEffect(wanted) {
                if (wanted > 0) {
                    window.toFront()
                    window.requestFocus()
                }
            }
            val isCalling = call != null
            LaunchedEffect(colors, isCalling) {
                val top = if (isCalling) Palette.call else colors
                when (Device.os) {
                    Os.WINDOWS -> runCatching { DesktopAudio.colorTitleBar(window.windowHandle, top.isDark, top.window.toArgb() and 0xFFFFFF) }
                    Os.MAC -> {
                        window.background = java.awt.Color(top.window.toArgb())
                        window.rootPane.putClientProperty("apple.awt.windowAppearance", if (top.isDark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua")
                        window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
                    }
                    Os.LINUX -> {}
                }
            }
            LaunchedEffect(Unit) {
                // Linux reports a little less than was asked for, so only the difference counts.
                // Otherwise the window would shrink with every start.
                val asked = app.preferences.now
                var first: DpSize? = null
                snapshotFlow { state.size }.collectLatest { size ->
                    delay(700)
                    val start = first ?: size.also { first = it }
                    app.preferences.change {
                        it.copy(
                            width = asked.width + (size.width - start.width).value.toInt(),
                            height = asked.height + (size.height - start.height).value.toInt(),
                        )
                    }
                }
            }
            val focus = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(focus) { isFocused = focus }

            val messages = remember { Messages() }
            CompositionLocalProvider(LocalEscape provides escape, LocalEnter provides enter, LocalMessages provides messages) {
                MeowerTheme(colors) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val hasPad = maxWidth >= 840.dp && maxHeight >= 480.dp
                        LaunchedEffect(hasPad) { keyboard.hasPadBesideCalls = hasPad }
                        App(app)
                        MessageLine(messages, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }

        val ringing = call?.takeIf { it.phase == ActiveCall.Phase.Incoming }
        if (ringing != null && !(isOpen && isFocused)) CallPopup(app, ringing, ::show)
    }
}

@androidx.compose.runtime.Composable
private fun MessageLine(messages: Messages, modifier: Modifier) {
    val text = messages.current
    var last by remember { mutableStateOf("") }
    LaunchedEffect(text) {
        if (text != null) {
            last = text
            delay(2_500)
            messages.clear()
        }
    }
    AnimatedVisibility(text != null, modifier.padding(bottom = 28.dp), enter = fadeIn(), exit = fadeOut()) {
        androidx.compose.material3.Surface(color = palette.solidCard, shape = RoundedCornerShape(22.dp), shadowElevation = 6.dp) {
            Text(last, Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
    }
}
