package io.github.starglower.meowersip.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.palette
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

data class GlassTab(val icon: ImageVector, val label: String, val badge: Int = 0)

/**
 * The floating bar at the bottom of a phone. The marked tab sits under a drop of clear glass that
 * can be tapped along or dragged; while it moves it bends the icons beneath it.
 */
@Composable
fun GlassTabBar(tabs: List<GlassTab>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = palette
    val scope = rememberCoroutineScope()
    val position = remember { Animatable(selected.toFloat()) }
    val lift = remember { Animatable(0f) }
    val coloured = rememberLayerBackdrop()

    LaunchedEffect(selected) {
        if (position.value == selected.toFloat()) return@LaunchedEffect
        launch { lift.animateTo(1f, spring(1f, 1200f)) }
        position.animateTo(selected.toFloat(), spring(0.78f, 420f))
        lift.animateTo(0f, spring(0.7f, 420f))
    }

    BoxWithConstraints(modifier.height(66.dp), contentAlignment = Alignment.CenterStart) {
        val tabWidth = (maxWidth - 10.dp) / tabs.size
        val tabPixels = with(LocalDensity.current) { tabWidth.toPx() }
        val last = tabs.lastIndex.toFloat()

        Row(
            Modifier
                .glass(blur = 8.dp, refraction = 20.dp)
                .draggable(
                    rememberDraggableState { delta ->
                        scope.launch { position.snapTo((position.value + delta / tabPixels).coerceIn(0f, last)) }
                    },
                    Orientation.Horizontal,
                    onDragStarted = { lift.animateTo(1f, spring(1f, 1200f)) },
                    onDragStopped = { velocity ->
                        val target = (position.value + velocity / tabPixels * 0.08f).roundToInt().coerceIn(0, tabs.lastIndex)
                        onSelect(target)
                        position.animateTo(target.toFloat(), spring(0.78f, 420f))
                        lift.animateTo(0f, spring(0.7f, 420f))
                    },
                )
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab -> Tab(tab, colors.text, index == selected) { onSelect(index) } }
        }

        // The same bar with icons in the accent colour, never seen itself: only the drop shows it. Without
        // its frosted glass, the list below would show through the drop and get in the way of the label.
        Row(
            Modifier
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(coloured)
                .glass(blur = 8.dp, refraction = 20.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { Tab(it, colors.accent, false, null) }
        }

        Box(
            Modifier
                .padding(horizontal = 5.dp)
                .graphicsLayer { translationX = position.value * tabPixels }
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(LocalBackdrop.current, coloured),
                    shape = { CircleShape },
                    effects = {
                        val up = lift.value.coerceIn(0f, 1f)
                        lens(11.dp.toPx() * up, 16.dp.toPx() * up, chromaticAberration = true)
                    },
                    highlight = { Highlight.Default.copy(alpha = lift.value.coerceIn(0f, 1f)) },
                    shadow = { Shadow(radius = 16.dp, alpha = lift.value.coerceIn(0f, 1f)) },
                    innerShadow = { InnerShadow(radius = 8.dp, alpha = lift.value.coerceIn(0f, 1f) * 0.7f) },
                    layerBlock = {
                        scaleX = 1f + 0.16f * lift.value
                        scaleY = 1f + 0.26f * lift.value
                    },
                    onDrawSurface = {
                        val rest = (1f - lift.value).coerceIn(0f, 1f)
                        drawRect((if (colors.isDark) Color.White else colors.accent).copy(alpha = 0.10f * rest))
                    },
                )
                .width(tabWidth)
                .height(56.dp),
        )
    }
}

@Composable
private fun RowScope.Tab(tab: GlassTab, color: Color, isSelected: Boolean, onClick: (() -> Unit)?) {
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .then(
                if (onClick == null) Modifier else Modifier
                    .hover(CircleShape, palette.accent.copy(alpha = 0.05f))
                    .clickable(interactionSource = null, indication = null, role = Role.Tab, onClick = onClick)
                    .semantics { selected = isSelected },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        TabFace(tab, color)
    }
}

@Composable
private fun TabFace(tab: GlassTab, color: Color) {
    Box {
        Icon(tab.icon, null, Modifier.size(25.dp), tint = color)
        if (tab.badge > 0) {
            Text(
                tab.badge.coerceAtMost(99).toString(), style = Type.tiny, color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 11.dp, y = (-5).dp)
                    .background(palette.red, CircleShape).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
    // "Einstellungen" would touch the round ends of the drop.
    val style = if (tab.label.length > 11) Type.tiny.copy(fontSize = Type.tiny.fontSize * 0.88f) else Type.tiny
    Text(tab.label, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The same, standing at the side of a tablet. */
@Composable
fun GlassRail(tabs: List<GlassTab>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = palette
    val position = animateFloatAsState(selected.toFloat(), spring(0.75f, 380f), label = "tab")
    val shape = RoundedCornerShape(34.dp)
    Box(modifier.glass(shape, blur = 8.dp, refraction = 20.dp).padding(6.dp)) {
        Box(
            Modifier
                .graphicsLayer { translationY = position.value * 72.dp.toPx() }
                .size(84.dp, 68.dp)
                .background((if (colors.isDark) Color.White else colors.accent).copy(alpha = 0.12f), RoundedCornerShape(28.dp)),
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEachIndexed { index, tab ->
                Column(
                    Modifier
                        .size(84.dp, 68.dp)
                        .hover(RoundedCornerShape(28.dp), colors.accent.copy(alpha = 0.05f))
                        .clickable(interactionSource = null, indication = null, role = Role.Tab) { onSelect(index) }
                        .semantics { this.selected = index == selected }
                        .padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    TabFace(tab, if (index == selected) colors.accent else colors.text)
                }
            }
        }
    }
}
