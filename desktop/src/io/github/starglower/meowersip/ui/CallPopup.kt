package io.github.starglower.meowersip.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.starglower.meowersip.MeowerApp
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.CallPurpose
import io.github.starglower.meowersip.phone.ActiveCall
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.glass.LocalBackdrop

/** An incoming call in the corner of the screen, above whatever the person is working on. */
@Composable
fun CallPopup(app: MeowerApp, call: ActiveCall, open: () -> Unit) {
    val state = rememberWindowState(position = WindowPosition.Aligned(Alignment.BottomEnd), size = DpSize(430.dp, 150.dp))
    Window(
        onCloseRequest = open, state = state, title = t(R.string.call_incoming), undecorated = true, transparent = true,
        // Must not take the keyboard away in the middle of a sentence.
        resizable = false, focusable = false, alwaysOnTop = true,
    ) {
        MeowerTheme(Palette.call) {
            val shape = RoundedCornerShape(28.dp)
            val backdrop = rememberLayerBackdrop()
            Box(Modifier.fillMaxSize().padding(12.dp).clip(shape).border(1.dp, Color.White.copy(alpha = 0.14f), shape).clickable(onClick = open)) {
                AmbientBackground(Modifier.layerBackdrop(backdrop))
                CompositionLocalProvider(LocalBackdrop provides backdrop) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                    ) {
                        Avatar(call.name, call.number, 58.dp)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                            Text(call.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val what = when (call.purpose) {
                                CallPurpose.ORDINARY -> R.string.call_incoming
                                CallPurpose.SCREENING -> R.string.screen_incoming
                                CallPurpose.LIVE_VOICEMAIL -> R.string.live_incoming
                            }
                            Text(t(what), style = Type.small, color = palette.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        GlassIcon(Icons.Rounded.CallEnd, t(R.string.call_decline), app.phone::hangUp, size = 54.dp, iconSize = 25.dp, tint = palette.red)
                        GlassIcon(Icons.Rounded.Call, t(R.string.call_answer), {
                            app.phone.answer()
                            open()
                        }, size = 54.dp, iconSize = 25.dp, tint = palette.green)
                    }
                }
            }
        }
    }
}
