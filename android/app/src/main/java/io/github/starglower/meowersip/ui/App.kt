package io.github.starglower.meowersip.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.phone.ActiveCall
import io.github.starglower.meowersip.phone.PhoneNotice
import io.github.starglower.meowersip.ui.glass.GlassRail
import io.github.starglower.meowersip.ui.glass.GlassTab
import io.github.starglower.meowersip.ui.glass.GlassTabBar
import io.github.starglower.meowersip.ui.glass.LocalBackdrop
import io.github.starglower.meowersip.ui.screens.AboutScreen
import io.github.starglower.meowersip.ui.screens.AccountScreen
import io.github.starglower.meowersip.ui.screens.CallsScreen
import io.github.starglower.meowersip.ui.screens.CheckScreen
import io.github.starglower.meowersip.ui.screens.DiagnosticsScreen
import io.github.starglower.meowersip.ui.screens.DirectoryScreen
import io.github.starglower.meowersip.ui.screens.InCallScreen
import io.github.starglower.meowersip.ui.screens.KeypadScreen
import io.github.starglower.meowersip.ui.screens.LicenceScreen
import io.github.starglower.meowersip.ui.screens.PeopleScreen
import io.github.starglower.meowersip.ui.screens.ScanScreen
import io.github.starglower.meowersip.ui.screens.SettingsScreen
import io.github.starglower.meowersip.ui.screens.SetupScreen
import io.github.starglower.meowersip.ui.screens.VoicemailScreen
import io.github.starglower.meowersip.ui.screens.VoicemailSetupScreen

/** Room for the bar at the side, and for the keypad next to the calls. */
enum class Room { PHONE, TABLET, WIDE }

val LocalRoom = staticCompositionLocalOf { Room.PHONE }

/** Setup on first launch, otherwise the tabs. Pages slide over them, and a call covers everything. */
@Composable
fun App(app: MeowerApp) = BoxWithConstraints(Modifier.fillMaxSize()) {
    // A phone on its side is wide too, but has no height for a rail.
    val room = when {
        maxWidth >= 840.dp && maxHeight >= 480.dp -> Room.WIDE
        maxWidth >= 600.dp && maxHeight >= 480.dp -> Room.TABLET
        else -> Room.PHONE
    }
    val nav = LocalNavigator.current
    val store by app.store.state.collectAsStateWithLifecycle()
    val call by app.phone.call.collectAsStateWithLifecycle()
    val ambient = rememberLayerBackdrop()

    CompositionLocalProvider(LocalRoom provides room, LocalBackdrop provides ambient) {
        AmbientBackground(Modifier.layerBackdrop(ambient))
        if (store.isSetUp) Tabs(app, room) else SetupScreen(app)

        val saved = rememberSaveableStateHolder()
        AnimatedContent(
            nav.pages.lastOrNull() to nav.pages.size,
            transitionSpec = {
                val direction = if (targetState.second >= initialState.second) 1 else -1
                (slideInHorizontally(spring(0.9f, 420f)) { it / 4 * direction } + fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(spring(0.9f, 420f)) { -it / 6 * direction } + fadeOut(tween(140)))
            },
            label = "pages",
        ) { (page, depth) ->
            if (page == null) return@AnimatedContent
            val layer = rememberLayerBackdrop()
            Box(Modifier.fillMaxSize()) {
                AmbientBackground(Modifier.layerBackdrop(layer))
                CompositionLocalProvider(LocalBackdrop provides layer) {
                    saved.SaveableStateProvider("$depth ${page::class.simpleName}") { PageContent(app, page) }
                }
            }
        }
        BackHandler(nav.pages.isNotEmpty() && call == null) { nav.back() }

        // Kept so that the screen does not go blank while it slides away.
        var shown by remember { mutableStateOf<ActiveCall?>(null) }
        LaunchedEffect(call) { if (call != null) shown = call }
        AnimatedVisibility(
            call != null, enter = slideInVertically(spring(0.88f, 380f)) { it / 3 } + fadeIn(tween(160)),
            exit = slideOutVertically(tween(260)) { it / 4 } + fadeOut(tween(220)),
        ) {
            LightSystemIcons()
            (call ?: shown)?.let { MeowerTheme(Palette.call) { InCallScreen(app, it) } }
        }
        Notices(app)
    }
}

/** The clock and its neighbours turn white, as the call screen is always dark. */
@Composable
private fun LightSystemIcons() {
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

@Composable
private fun PageContent(app: MeowerApp, page: Page) = when (page) {
    is Page.Account -> AccountScreen(app, page.form)
    is Page.Check -> CheckScreen(app, page)
    is Page.Directory -> DirectoryScreen(app, page.isSetup)
    Page.Voicemail -> VoicemailSetupScreen(app)
    Page.Scan -> ScanScreen()
    Page.About -> AboutScreen()
    is Page.Licence -> LicenceScreen(page.name, page.file)
    Page.Diagnostics -> DiagnosticsScreen(app)
}

@Composable
private fun Tabs(app: MeowerApp, room: Room) {
    val nav = LocalNavigator.current
    val waiting by app.phone.voicemailCount.collectAsStateWithLifecycle()
    val tabs = buildList {
        add(AppTab.CALLS to GlassTab(Icons.Rounded.Call, t(R.string.tab_calls)))
        add(AppTab.PEOPLE to GlassTab(Icons.Rounded.People, t(R.string.tab_people)))
        // With room for it, the keypad sits next to the calls instead.
        if (room != Room.WIDE) add(AppTab.KEYPAD to GlassTab(Icons.Rounded.Dialpad, t(R.string.tab_keypad)))
        add(AppTab.VOICEMAIL to GlassTab(Icons.Rounded.Voicemail, t(R.string.tab_voicemail), waiting))
        add(AppTab.SETTINGS to GlassTab(Icons.Rounded.Settings, t(R.string.tab_settings)))
    }
    val selected = tabs.indexOfFirst { it.first == nav.tab }.coerceAtLeast(0)
    val content = rememberLayerBackdrop()
    val below = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BackHandler(nav.pages.isEmpty() && selected != 0) { nav.tab = AppTab.CALLS }

    LaunchedEffect(Unit) { app.directory.syncIfOld() }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(content)) {
            AmbientBackground()
            CompositionLocalProvider(LocalBarHeight provides if (room == Room.PHONE) below + 84.dp else below) {
                Box(Modifier.padding(start = if (room == Room.PHONE) 0.dp else 116.dp)) {
                    val saved = rememberSaveableStateHolder()
                    AnimatedContent(
                        tabs[selected].first,
                        transitionSpec = {
                            (fadeIn(tween(170)) + scaleIn(tween(220), 0.985f)) togetherWith (fadeOut(tween(110)) + scaleOut(tween(160), 0.99f))
                        },
                        label = "tabs",
                    ) { tab ->
                        saved.SaveableStateProvider(tab) {
                            when (tab) {
                                AppTab.CALLS -> CallsScreen(app)
                                AppTab.PEOPLE -> PeopleScreen(app)
                                AppTab.KEYPAD -> KeypadScreen(app)
                                AppTab.VOICEMAIL -> VoicemailScreen(app)
                                AppTab.SETTINGS -> SettingsScreen(app)
                            }
                        }
                    }
                }
            }
        }
        CompositionLocalProvider(LocalBackdrop provides content) {
            val faces = tabs.map { it.second }
            if (room == Room.PHONE) {
                GlassTabBar(
                    faces, selected, { nav.tab = tabs[it].first },
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 18.dp).padding(bottom = below + 10.dp)
                        .widthIn(max = 460.dp).fillMaxWidth(),
                )
            } else {
                GlassRail(faces, selected, { nav.tab = tabs[it].first }, Modifier.align(Alignment.CenterStart).padding(start = 14.dp))
            }
        }
    }
}

@Composable
private fun Notices(app: MeowerApp) {
    val notice by app.phone.notice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val close = { app.phone.notice.value = null }
    val current = notice ?: return
    AlertDialog(
        onDismissRequest = close,
        text = { Text(t(current.text)) },
        confirmButton = { TextButton(close) { Text(t(R.string.common_ok)) } },
        dismissButton = if (current != PhoneNotice.MICROPHONE) null else {
            {
                TextButton({
                    close()
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
                }) { Text(t(R.string.alert_openSettings)) }
            }
        },
        containerColor = palette.solidCard,
    )
}
