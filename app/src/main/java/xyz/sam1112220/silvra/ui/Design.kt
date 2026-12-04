package xyz.sam1112220.silvra.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import xyz.sam1112220.silvra.data.Prefs

// ------------------------------------------------------------------ the setting

/** 软件设计风格: Google Pixel (Material 3 Expressive, default) or iOS 27 (Apple Liquid Glass). */
enum class DesignStyle(val key: String) {
    PIXEL("pixel"), IOS("ios");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: PIXEL
    }
}

/** Current design style, persisted in the app settings; every screen recomposes when it changes (no restart). */
object Design {
    private val _style = MutableStateFlow(DesignStyle.PIXEL)
    private var loaded = false
    val style: StateFlow<DesignStyle>
        get() {
            if (!loaded) { loaded = true; _style.value = DesignStyle.of(Prefs.designStyle) }
            return _style
        }

    fun set(s: DesignStyle) {
        loaded = true
        Prefs.designStyle = s.key
        _style.value = s
    }
}

val LocalDesign = staticCompositionLocalOf { DesignStyle.PIXEL }

/** Bottom space screens leave free for the floating iOS tab bar (0 with the Material navigation bar). */
val LocalBottomInset = staticCompositionLocalOf { 0.dp }

@Composable
fun isIos() = LocalDesign.current == DesignStyle.IOS

// ------------------------------------------------------------------ iOS look: colours, shapes, type

/** iOS system colours (light): grouped background, white cells, system blue, separators. */
internal val IosLight = lightColorScheme(
    primary = Color(0xFF007AFF), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF), onPrimaryContainer = Color(0xFF00326B),
    secondary = Color(0xFF8E8E93), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5EA), onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = Color(0xFF34C759), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD9F6E0), onTertiaryContainer = Color(0xFF0B3D1A),
    error = Color(0xFFFF3B30), onError = Color.White, errorContainer = Color(0xFFFFE1DF), onErrorContainer = Color(0xFF5C0A05),
    background = Color(0xFFF2F2F7), onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE5E5EA), onSurfaceVariant = Color(0xFF6C6C70),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFFFFF), surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF), surfaceContainerHighest = Color(0xFFFFFFFF),
    outline = Color(0xFFC6C6C8), outlineVariant = Color(0xFFD1D1D6),
    inverseSurface = Color(0xFF1C1C1E), inverseOnSurface = Color.White, inversePrimary = Color(0xFF0A84FF),
)

/** iOS system colours (dark): black background, elevated grey cells. */
internal val IosDark = darkColorScheme(
    primary = Color(0xFF0A84FF), onPrimary = Color.White,
    primaryContainer = Color(0xFF0A3A73), onPrimaryContainer = Color(0xFFD6E8FF),
    secondary = Color(0xFF98989F), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF3A3A3C), onSecondaryContainer = Color.White,
    tertiary = Color(0xFF30D158), onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF0F3D1E), onTertiaryContainer = Color(0xFFCFF5DA),
    error = Color(0xFFFF453A), onError = Color.White, errorContainer = Color(0xFF5C120D), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF000000), onBackground = Color.White,
    surface = Color(0xFF1C1C1E), onSurface = Color.White,
    surfaceVariant = Color(0xFF2C2C2E), onSurfaceVariant = Color(0xFF98989F),
    surfaceContainerLowest = Color(0xFF000000), surfaceContainerLow = Color(0xFF1C1C1E), surfaceContainer = Color(0xFF1C1C1E),
    surfaceContainerHigh = Color(0xFF2C2C2E), surfaceContainerHighest = Color(0xFF2C2C2E),
    outline = Color(0xFF38383A), outlineVariant = Color(0xFF48484A),
    inverseSurface = Color.White, inverseOnSurface = Color.Black, inversePrimary = Color(0xFF007AFF),
)

internal val IosShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(22.dp),
)

/** Tighter, heavier titles and a 17 sp body, like iOS text styles. */
internal val IosTypography: Typography = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = t.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.copy(fontSize = 17.sp, letterSpacing = (-0.2).sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 15.sp, letterSpacing = (-0.1).sp),
        bodySmall = t.bodySmall.copy(fontSize = 13.sp, letterSpacing = 0.sp),
        labelLarge = t.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    )
}

// ------------------------------------------------------------------ iOS press feedback (no ripple)

/** Spring scale-down with a faint highlight on press, used for every clickable in the iOS style. */
object PressScaleIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressScaleNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 0x51A7
}

private class PressScaleNode(private val source: InteractionSource) : androidx.compose.ui.Modifier.Node(), DrawModifierNode {
    private val pressScale = Animatable(1f)
    private val highlight = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> {
                        launch { pressScale.animateTo(0.965f, spring(dampingRatio = 0.7f, stiffness = 900f)) }
                        launch { highlight.animateTo(1f, tween(80)) }
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        launch { pressScale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 420f)) }
                        launch { highlight.animateTo(0f, tween(260)) }
                    }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        scale(pressScale.value) { this@draw.drawContent() }
        if (highlight.value > 0f) drawRect(Color(0xFF8E8E93).copy(alpha = 0.12f * highlight.value))
    }
}

// ------------------------------------------------------------------ controls

/**
 * M3 switch (Pixel) or a glowing liquid toggle (iOS): green track with a soft green glow when on, a glass thumb with a
 * specular rim, sliding on a spring.
 */
@Composable
fun StyledSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    if (!isIos()) {
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        return
    }
    val dark = glassIsDark()
    val travel by animateDpAsState(if (checked) 20.dp else 0.dp, spring(dampingRatio = 0.62f, stiffness = 520f), label = "thumb")
    val on by animateFloatAsState(if (checked) 1f else 0f, tween(200), label = "track")
    val green = MaterialTheme.colorScheme.tertiary
    val offTrack = if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.09f)
    val track = androidx.compose.ui.graphics.lerp(offTrack, green, on)
    Box(
        Modifier.size(51.dp, 31.dp)
            .drawBehind {
                // Soft glow of the lit track.
                if (on > 0.01f) drawRoundRect(Brush.radialGradient(listOf(green.copy(alpha = 0.45f * on), Color.Transparent),
                    center = center, radius = size.width * 0.8f), topLeft = Offset(-size.width * 0.3f, -size.height * 0.6f),
                    size = Size(size.width * 1.6f, size.height * 2.2f), cornerRadius = CornerRadius(size.height))
            }
            .glassLight(RoundedCornerShape(50), dark)
            .clip(RoundedCornerShape(50)).background(track.copy(alpha = if (enabled) 1f else 0.45f))
            .then(if (onCheckedChange != null) Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange) else Modifier)
            .padding(2.dp),
    ) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(travel.roundToPx(), 0) }.size(27.dp)
            .shadow(3.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
            .glassLight(CircleShape, false)
            .clip(CircleShape).background(Brush.verticalGradient(listOf(Color.White, Color(0xFFF2F2F7)))))
    }
}

/** Top bar: Material (Pixel) or a centred iOS bar on transparent glass (the GlassScreen bar behind it blurs). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StyledTopBar(title: @Composable () -> Unit, navigationIcon: @Composable () -> Unit = {}, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    if (!isIos()) {
        TopAppBar(title = title, navigationIcon = navigationIcon, actions = actions)
        return
    }
    val cs = MaterialTheme.colorScheme
    CenterAlignedTopAppBar(
        title = title, navigationIcon = navigationIcon, actions = actions,
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent,
            titleContentColor = cs.onBackground, navigationIconContentColor = cs.primary, actionIconContentColor = cs.primary),
    )
}

/**
 * Settings group: Material section header (Pixel), or an iOS inset grouped Liquid Glass card with a small caption and
 * translucent hairline dividers. Inside the card rows are transparent so the glass shows through.
 */
@Composable
fun SettingsGroup(title: String?, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    if (!isIos()) {
        Column(Modifier.fillMaxWidth()) {
            title?.let { SectionHeader(it) }
            content()
            footer?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
        }
        return
    }
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.fillMaxWidth().padding(top = if (title == null) 20.dp else 6.dp)) {
        title?.let {
            Text(it.uppercase(), Modifier.padding(start = 32.dp, end = 32.dp, top = 18.dp, bottom = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, letterSpacing = 0.3.sp)
        }
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().liquidGlassSurface(shape, elevation = 6.dp)) {
            MaterialTheme(colorScheme = cs.copy(surface = Color.Transparent, surfaceContainerHighest = Color.Transparent)) { content() }
        }
        footer?.let { Text(it, Modifier.padding(start = 32.dp, end = 32.dp, top = 6.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
    }
}

/** Translucent hairline between rows of an iOS glass group (nothing in the Pixel style). */
@Composable
fun GroupDivider(inset: Dp = 16.dp) {
    if (isIos()) HorizontalDivider(Modifier.padding(start = inset), thickness = 0.5.dp,
        color = if (glassIsDark()) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f))
}

// ------------------------------------------------------------------ Liquid Glass controls

/** Liquid Glass surface (kept for existing callers): see [liquidGlassSurface]. */
@Composable
fun Modifier.liquidGlass(shape: androidx.compose.ui.graphics.Shape, tint: Color = Color.Unspecified): Modifier = liquidGlassSurface(shape, tint)

/**
 * Round remote button: tonal Material icon button (Pixel), or a liquid glass lens with touch physics (iOS).
 * [primary] makes it the accent lens (play / OK) with the AGSL lens sheen on Android 13+.
 */
@Composable
fun RemoteButton(icon: ImageVector?, description: String, size: Dp = 48.dp, primary: Boolean = false, text: String? = null, onClick: () -> Unit) {
    if (!isIos()) {
        val content: @Composable () -> Unit = {
            if (icon != null) Icon(icon, description, Modifier.size(if (size >= 64.dp) 32.dp else 24.dp))
            else Text(text ?: description, style = MaterialTheme.typography.titleMedium)
        }
        if (primary) androidx.compose.material3.FilledIconButton(onClick = onClick, modifier = Modifier.size(size), shape = CircleShape) { content() }
        else androidx.compose.material3.FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(size)) { content() }
        return
    }
    LiquidKey(description, size, onClick, primary = primary, sheen = primary) {
        if (icon != null) Icon(icon, null, Modifier.size(if (size >= 64.dp) 30.dp else 22.dp))
        else Text(text ?: description, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

/** A labelled capsule control (e.g. 键盘输入): tonal button (Pixel) or a liquid glass capsule (iOS). */
@Composable
fun CapsuleButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (!isIos()) {
        androidx.compose.material3.FilledTonalButton(onClick = onClick, modifier = modifier) {
            Icon(icon, null, Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
            Text(label)
        }
        return
    }
    val cs = MaterialTheme.colorScheme
    LiquidKey(label, size = Dp.Unspecified, onClick = onClick, modifier = modifier.height(50.dp), shape = RoundedCornerShape(50)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = cs.primary)
            androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = cs.primary)
        }
    }
}

/**
 * Floating Liquid Glass tab bar (iOS): a detached capsule that live-blurs the content scrolling under it, with a glass
 * lens gliding to the selected tab on a low-bouncy spring. The lens stretches sideways while it travels, carries a
 * brighter specular rim and, on Android 13+, the AGSL lens sheen; the active icon and label glow.
 */
@Composable
fun GlassTabBar(items: List<Pair<ImageVector, String>>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val dark = glassIsDark()
    val shape = RoundedCornerShape(50)
    val haze = LocalAppHaze.current
    val view = androidx.compose.ui.platform.LocalView.current
    BoxWithConstraints(
        modifier.fillMaxWidth().height(GLASS_BAR_HEIGHT)
            .then(if (haze != null) Modifier.liquidGlassBlur(haze, shape, strong = true, elevation = 22.dp) else Modifier.liquidGlassSurface(shape, elevation = 22.dp))
            .padding(5.dp),
    ) {
        val slot = maxWidth / items.size
        val slotPx = with(androidx.compose.ui.platform.LocalDensity.current) { slot.toPx() }
        val lens = remember { Animatable(selected.toFloat()) }
        androidx.compose.runtime.LaunchedEffect(selected) {
            lens.animateTo(selected.toFloat(), spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow))
        }
        // Lens: position from the spring, horizontal stretch from its speed (slots per second).
        Box(
            Modifier.fillMaxHeight().width(slot)
                .graphicsLayer {
                    translationX = lens.value * slotPx
                    val stretch = (kotlin.math.abs(lens.velocity) * 0.06f).coerceAtMost(0.28f)
                    scaleX = 1f + stretch
                    scaleY = 1f - stretch * 0.25f
                }
                .glassLight(shape, dark, boost = { 0.6f })
                .lensSheen(shape)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(
                    (if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.75f)),
                    cs.primary.copy(alpha = if (dark) 0.20f else 0.12f)))),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            items.forEachIndexed { i, (icon, label) ->
                val active = i == selected
                val lit by animateFloatAsState(if (active) 1f else 0f, tween(220), label = "lit")
                val color = androidx.compose.ui.graphics.lerp(cs.onSurfaceVariant, cs.primary, lit)
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(shape)
                        .clickable(role = Role.Tab, indication = null, interactionSource = remember { MutableInteractionSource() }) {
                            if (!active) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                            onSelect(i)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icon, null, Modifier.size(24.dp).drawBehind {
                        if (lit > 0.01f) drawCircle(Brush.radialGradient(listOf(cs.primary.copy(alpha = 0.35f * lit), Color.Transparent)), radius = size.minDimension)
                    }, tint = color)
                    Text(label, fontSize = 10.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, color = color, maxLines = 1)
                }
            }
        }
    }
}

val GLASS_BAR_HEIGHT = 64.dp
