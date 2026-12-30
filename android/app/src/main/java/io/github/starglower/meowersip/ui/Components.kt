package io.github.starglower.meowersip.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.starglower.meowersip.R
import io.github.starglower.meowersip.core.LineState
import io.github.starglower.meowersip.phone.Status
import io.github.starglower.meowersip.ui.glass.GlassIcon
import io.github.starglower.meowersip.ui.glass.LocalBackdrop
import io.github.starglower.meowersip.ui.glass.glass

/** What the tab bar covers at the bottom, so that lists can end above it. */
val LocalBarHeight = compositionLocalOf { 0.dp }

/**
 * Every screen: a list that scrolls under floating glass buttons. "title" is large at the top of the
 * list, "header" small between the buttons.
 */
@Composable
fun Screen(
    title: String? = null,
    header: String? = null,
    onBack: (() -> Unit)? = null,
    leading: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    list: LazyListScope.() -> Unit,
) = Frame(header, onBack, leading, actions, bottom) { padding ->
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = padding, verticalArrangement = Arrangement.Top) {
        if (title != null) {
            item(key = "title") {
                Text(title, style = Type.hero, modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 14.dp).semantics { heading() })
            }
        }
        list()
    }
}

/** Glass buttons at the top, an optional glass button at the bottom, and anything in between. */
@Composable
fun Frame(
    header: String? = null,
    onBack: (() -> Unit)? = null,
    leading: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val layer = rememberLayerBackdrop()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val below = maxOf(WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding(), LocalBarHeight.current)
    val side = maxOf(16.dp, (maxWidth - 680.dp) / 2)

    Box(
        Modifier.fillMaxSize().layerBackdrop(layer).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            // Text fades out before it gets under the clock.
            val height = (top + 58.dp).toPx()
            drawRect(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.05f), 0.45f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black, endY = height),
                size = Size(size.width, height),
                blendMode = BlendMode.DstIn,
            )
        },
    ) {
        content(PaddingValues(side, top + 64.dp, side, below + if (bottom == null) 24.dp else 96.dp))
    }

    CompositionLocalProvider(LocalBackdrop provides rememberCombinedBackdrop(LocalBackdrop.current, layer)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).height(48.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) GlassIcon(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.common_back), onBack)
            leading()
            Text(
                header.orEmpty(), Modifier.weight(1f).semantics { heading() }, style = Type.headline, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
        if (bottom != null) {
            Column(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp).padding(bottom = below + 14.dp)
                    .widthIn(max = 440.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = bottom,
            )
        }
    }
}

// Lists

private val radius = 24.dp

private fun cardShape(index: Int, count: Int): RoundedCornerShape {
    val top = if (index == 0) radius else 0.dp
    val bottom = if (index == count - 1) radius else 0.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
fun GroupTitle(text: String) = Text(
    text, style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = palette.secondary,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 7.dp).semantics { heading() },
)

/** A card of rows with an optional title above and a hint below. */
@Composable
fun Group(title: String? = null, hint: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(bottom = 26.dp)) {
        if (title != null) GroupTitle(title)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(radius)).background(palette.card), content = content)
        if (hint != null) {
            Text(hint, style = Type.small, color = palette.secondary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        }
    }
}

/** The same look for lists that may be long. */
fun <T> LazyListScope.group(title: String?, items: List<T>, key: (T) -> Any, row: @Composable (T) -> Unit) {
    if (items.isEmpty()) return
    if (title != null) item(key = "title $title") { GroupTitle(title) }
    itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
        Column(Modifier.animateItem().clip(cardShape(index, items.size)).background(palette.card)) {
            if (index > 0) Line()
            row(item)
        }
    }
    item(key = "end $title") { Spacer(Modifier.height(26.dp)) }
}

@Composable
fun Line() = Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(1.dp).background(palette.line))

@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    color: Color = LocalContentColor.current,
    opens: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    /** In place of the title and detail. */
    body: (@Composable ColumnScope.() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick) else Modifier)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(23.dp), tint = if (color == LocalContentColor.current) palette.accent else color)
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            if (body != null) body() else Text(title, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = Type.small.digits, color = palette.secondary, maxLines = 6)
        }
        trailing?.invoke()
        if (opens) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = palette.secondary)
    }
}

@Composable
fun ToggleRow(title: String, isOn: Boolean, detail: String? = null, onChange: (Boolean) -> Unit) =
    ListRow(title, detail = detail, onClick = { onChange(!isOn) }) {
        Switch(
            isOn, onChange, Modifier.clearAndSetSemantics {},
            colors = SwitchDefaults.colors(uncheckedTrackColor = palette.line, uncheckedBorderColor = palette.secondary),
        )
    }

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "",
    keyboard: KeyboardType = KeyboardType.Text,
    isSecret: Boolean = false,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
) {
    var isShown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        label = { Text(label) },
        placeholder = { Text(placeholder, color = palette.secondary.copy(alpha = 0.6f)) },
        singleLine = true,
        shape = RoundedCornerShape(15.dp),
        visualTransformation = if (isSecret && !isShown) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization, autoCorrectEnabled = false, keyboardType = if (isSecret) KeyboardType.Password else keyboard,
        ),
        trailingIcon = if (!isSecret) null else {
            {
                IconButton({ isShown = !isShown }) {
                    Icon(if (isShown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, t(R.string.password_show))
                }
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = palette.line, unfocusedContainerColor = Color.Transparent, focusedContainerColor = Color.Transparent,
        ),
    )
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, action: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(56.dp), tint = palette.accent)
        Text(title, style = Type.title, textAlign = TextAlign.Center)
        Text(text, color = palette.secondary, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(8.dp))
            action()
        }
    }
}

// People

private val avatarColors = listOf(
    0xFFED8C38 to 0xFFC4571F, 0xFFDB6159 to 0xFFA33347, 0xFF339E91 to 0xFF146B73,
    0xFF7378D1 to 0xFF47479E, 0xFF8CA142 to 0xFF577324, 0xFFA866A8 to 0xFF733B7A,
).map { (top, bottom) -> Color(top) to Color(bottom) }

/** Initials on a warm colour that is always the same for the same number. */
@Composable
fun Avatar(name: String?, number: String, size: Dp = 44.dp, line: LineState? = null) {
    val initials = name.orEmpty().split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase()
    val (top, bottom) = avatarColors[number.sumOf { it.code } % avatarColors.size]
    Box(Modifier.size(size).clearAndSetSemantics {}) {
        Box(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(top, bottom)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (initials.isEmpty()) Icon(Icons.Rounded.Person, null, Modifier.size(size * 0.55f), tint = Color.White)
            else Text(initials, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.37f).sp, lineHeight = (size.value * 0.4f).sp)
        }
        if (line != null) LineBadge(line, maxOf(13.dp, size * 0.32f), Modifier.align(Alignment.BottomEnd))
    }
}

/** Free, ringing, busy or offline. The shape says it too, not only the colour. */
@Composable
private fun LineBadge(state: LineState, size: Dp, modifier: Modifier = Modifier) {
    val colors = palette
    val color = when (state) {
        LineState.FREE -> colors.green
        LineState.RINGING -> Color(0xFFF08A1D)
        LineState.BUSY -> colors.red
        LineState.OFFLINE -> Color(0xFF8F8580)
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val edge = 1.5.dp.toPx()
            drawCircle(colors.window)
            if (state == LineState.OFFLINE) {
                drawCircle(color, this.size.minDimension / 2 - edge * 1.8f, style = Stroke(this.size.minDimension * 0.17f))
            } else {
                drawCircle(color, this.size.minDimension / 2 - edge)
            }
            if (state == LineState.BUSY) {
                val half = this.size.width * 0.2f
                drawLine(Color.White, center - Offset(half, 0f), center + Offset(half, 0f), this.size.width * 0.14f, StrokeCap.Round)
            }
        }
        if (state == LineState.RINGING) Icon(Icons.Rounded.Notifications, null, Modifier.size(size * 0.62f), tint = Color.White)
    }
}

/** The app's mark: a paw with rings spreading from it, as on the icon. */
@Composable
fun PawMark(size: Dp, isRinging: Boolean = true) {
    val color = palette.accent
    val wave = rememberInfiniteTransition(label = "paw")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "wave")
    Canvas(Modifier.size(size * 1.7f, size).clearAndSetSemantics {}) {
        val unit = size.toPx() / 760f
        paw(color, unit, Offset(center.x - 486f * unit, center.y - 535f * unit))
        if (!isRinging) return@Canvas
        for (side in listOf(-1f, 1f)) for (ring in 0..2) {
            val glow = 0.25f + 0.75f * (1f - ((wave.value * 3 - ring + 3) % 3) / 3)
            val r = (330f + ring * 92f) * unit
            drawArc(
                color.copy(alpha = glow), if (side < 0) 152f else -28f, 56f, false, center - Offset(r, r), Size(r * 2, r * 2),
                style = Stroke(38f * unit, cap = StrokeCap.Round),
            )
        }
    }
}

/** The same shapes as scripts/make_icon.py. */
private fun DrawScope.paw(color: Color, unit: Float, origin: Offset) {
    fun bean(x: Float, y: Float, rx: Float, ry: Float, angle: Float = 0f) {
        val at = origin + Offset(x, y) * unit
        rotate(-angle, at) { drawOval(color, at - Offset(rx, ry) * unit, Size(rx * 2, ry * 2) * unit) }
    }
    bean(262f, 492f, 72f, 94f, 26f)
    bean(396f, 356f, 78f, 108f, 9f)
    bean(576f, 354f, 78f, 108f, -9f)
    bean(708f, 488f, 72f, 94f, -26f)
    bean(486f, 668f, 152f, 130f)
    bean(390f, 726f, 108f, 98f)
    bean(582f, 726f, 108f, 98f)
}

/** Whether calls can be made right now, in one line of glass. */
@Composable
fun StatusPill(status: Status, isDemo: Boolean, extension: String, isGlass: Boolean = true) {
    val (color, text) = when (status) {
        Status.Ready -> palette.green to if (isDemo) t(R.string.status_demo) else t(R.string.status_ready, extension)
        Status.Connecting -> palette.orange to t(R.string.status_connecting)
        Status.Off -> palette.secondary to t(R.string.status_off)
        is Status.Failed -> palette.red to t(R.string.status_failed)
    }
    Row(
        (if (isGlass) Modifier.glass().height(46.dp).padding(horizontal = 17.dp) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = text },
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).background(color, CircleShape))
        Text(text, Modifier.clearAndSetSemantics {}, style = Type.small.copy(fontWeight = FontWeight.Medium), maxLines = 1)
    }
}
