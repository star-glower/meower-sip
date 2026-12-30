// An imitation of the iPhone's Liquid Glass. The bending of light is done by the "backdrop" library
// (github.com/Kyant0/AndroidLiquidGlass, Apache-2.0); how things react to a finger follows its examples.
package io.github.starglower.meowersip.ui.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import io.github.starglower.meowersip.ui.ConfirmHandler
import io.github.starglower.meowersip.ui.Hint
import io.github.starglower.meowersip.ui.Type
import io.github.starglower.meowersip.ui.palette
import kotlin.math.tanh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What is behind a piece of glass at this place. Glass must never be drawn into its own backdrop. */
val LocalBackdrop = staticCompositionLocalOf<Backdrop> { error("no backdrop") }

/** How glass gives way under a finger: it swells, leans towards the finger and lights up there. */
class Press(private val scope: CoroutineScope) {
    private val amount = Animatable(0f)
    private val position = Animatable(Offset.Zero, Offset.VectorConverter)
    private var start = Offset.Zero
    val progress get() = amount.value
    val at get() = position.value
    val pull get() = position.value - start

    /** Only watches; the click itself is handled elsewhere. */
    val gestures = Modifier.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            start = down.position
            scope.launch { position.snapTo(down.position) }
            scope.launch { amount.animateTo(1f, spring(0.6f, 500f)) }
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
                event.changes.firstOrNull()?.let { change -> scope.launch { position.snapTo(change.position) } }
            } while (event.changes.any { it.pressed })
            scope.launch { amount.animateTo(0f, spring(0.45f, 320f)) }
            scope.launch { position.animateTo(start, spring(0.5f, 300f)) }
        }
    }

    val light = Modifier.drawWithContent {
        if (progress > 0f) {
            drawRect(Color.White.copy(alpha = 0.08f * progress.coerceIn(0f, 1f)), blendMode = BlendMode.Plus)
            drawRect(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.28f * progress.coerceIn(0f, 1f)), Color.Transparent),
                    at, size.maxDimension.coerceAtLeast(1f) * 0.8f,
                ),
                blendMode = BlendMode.Plus,
            )
        }
        drawContent()
    }
}

@Composable
fun rememberPress(): Press {
    val scope = rememberCoroutineScope()
    return remember(scope) { Press(scope) }
}

/** Answers the pointer of a mouse. A finger never sees it. */
@Composable
fun Modifier.hover(shape: Shape, color: Color = palette.accent.copy(alpha = 0.1f)): Modifier {
    val source = remember { MutableInteractionSource() }
    val isOver by source.collectIsHoveredAsState()
    val amount by animateFloatAsState(if (isOver) 1f else 0f, tween(130), label = "hover")
    return hoverable(source).background(color.copy(alpha = color.alpha * amount), shape)
}

@Composable
fun Modifier.glass(
    shape: CornerBasedShape = CircleShape,
    tint: Color = Color.Unspecified,
    press: Press? = null,
    blur: Dp = 5.dp,
    refraction: Dp = 14.dp,
): Modifier {
    val body = palette.glass
    val isDark = palette.isDark
    return this
        .drawBackdrop(
            backdrop = LocalBackdrop.current,
            shape = { shape },
            effects = {
                vibrancy()
                blur(blur.toPx())
                lens(refraction.toPx(), refraction.toPx() * 1.8f, chromaticAberration = press != null)
            },
            highlight = { Highlight.Default.copy(alpha = if (isDark) 0.55f else 0.9f) },
            shadow = { Shadow(radius = 14.dp, color = Color.Black.copy(alpha = if (isDark) 0.28f else 0.09f)) },
            layerBlock = press?.let {
                {
                    val swell = 1f + it.progress * 5.dp.toPx() / size.height.coerceAtLeast(1f)
                    val limit = size.minDimension.coerceAtLeast(1f)
                    translationX = limit * tanh(0.05f * it.pull.x / limit) * it.progress
                    translationY = limit * tanh(0.05f * it.pull.y / limit) * it.progress
                    scaleX = swell
                    scaleY = swell
                }
            },
            onDrawSurface = {
                if (tint.isSpecified) {
                    drawRect(tint, blendMode = BlendMode.Hue)
                    drawRect(tint.copy(alpha = tint.alpha * 0.82f))
                } else {
                    drawRect(body)
                }
            },
        )
        .then(if (press == null) Modifier else 
            Modifier.clip(shape)
                .hover(shape, if (tint.isSpecified) Color.White.copy(alpha = 0.18f) else palette.accent.copy(alpha = 0.12f))
                .then(press.light).then(press.gestures),
        )
}

/** Text on coloured glass is white or nearly black, whichever can be read. */
@Composable
fun onGlass(tint: Color): Color = when {
    !tint.isSpecified -> palette.text
    tint.luminance() > 0.42f -> Color(0xFF241307)
    else -> Color.White
}

@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isProminent: Boolean = false,
    isBusy: Boolean = false,
    enabled: Boolean = true,
    tint: Color = if (isProminent) palette.accent else Color.Unspecified,
) {
    val press = rememberPress()
    val isOn = enabled && !isBusy
    if (isProminent) ConfirmHandler(isOn, onClick)
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .glass(tint = tint, press = press.takeIf { isOn })
            .clickable(interactionSource = null, indication = null, enabled = isOn, role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides onGlass(tint)) {
            if (isBusy) {
                CircularProgressIndicator(Modifier.size(22.dp), color = LocalContentColor.current, strokeWidth = 2.5.dp)
            } else {
                if (icon != null) Icon(icon, null, Modifier.size(22.dp))
                Text(text, style = Type.headline, textAlign = TextAlign.Center)
            }
        }
    }
}

/** Round glass around anything, with a name for screen readers. */
@Composable
fun GlassCircle(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    tint: Color = Color.Unspecified,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    /** Off where the name can be read next to it. */
    isHinted: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val press = rememberPress()
    Hint(label.takeIf { isHinted }, modifier) { outer ->
        Box(
            outer
                .alpha(if (enabled) 1f else 0.4f)
                .glass(tint = tint, press = press.takeIf { enabled })
                .combinedClickable(
                    interactionSource = null, indication = null, enabled = enabled, role = Role.Button,
                    onLongClick = onLongClick, onClick = onClick,
                )
                .semantics { contentDescription = label }
                .size(size),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides onGlass(tint)) { content() }
        }
    }
}

@Composable
fun GlassIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    iconSize: Dp = 23.dp,
    tint: Color = Color.Unspecified,
    enabled: Boolean = true,
    isHinted: Boolean = true,
) = GlassCircle(label, onClick, modifier, size, tint, enabled, isHinted = isHinted) { Icon(icon, null, Modifier.size(iconSize)) }
