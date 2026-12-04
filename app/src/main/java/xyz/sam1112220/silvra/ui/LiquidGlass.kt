package xyz.sam1112220.silvra.ui

import android.graphics.RuntimeShader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import kotlinx.coroutines.launch

/*
 * Liquid Glass for the iOS 27 style. Never used by the Pixel style.
 *
 * Layers of one glass element (outer to inner):
 *  1. soft ambient shadow, so it floats;
 *  2. live backdrop blur of whatever scrolls underneath (Haze: RenderEffect blur on Android 12+, a luminous tinted
 *     fallback below), only on container layers (top bar, tab bar, search capsule) to keep overdraw low; other glass
 *     uses a translucent tint over the ambient light layer;
 *  3. vibrancy: a white tint plus a faint overlay-blended light so colours behind glow instead of going grey;
 *  4. inner sheen: rgba(255,255,255,0.16) at the top fading to 0.03 by the middle;
 *  5. optical rim (1.1 dp): bright top-left specular (0.62), thin sides (0.12), soft bottom bounce light (0.26);
 *  6. on Android 13+, an AGSL lens sheen on the prominent capsules (tab lens, remote OK key).
 */

/** Haze area of the whole app content (under the floating tab bar). */
val LocalAppHaze = staticCompositionLocalOf<HazeState?> { null }

/** Haze area of the current screen; floating controls inside it blur what scrolls underneath. */
val LocalScreenHaze = staticCompositionLocalOf<HazeState?> { null }

/** Height of the floating glass top bar of the current screen (0 in the Pixel style): lists start below it. */
val LocalTopInset = staticCompositionLocalOf { 0.dp }

@Composable
fun glassIsDark(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.4f

/** Backdrop-blur style for glass containers (bars, search capsule). */
@Composable
fun glassHazeStyle(strong: Boolean = false): HazeStyle {
    val dark = glassIsDark()
    val bg = MaterialTheme.colorScheme.background
    return if (dark) HazeStyle(
        backgroundColor = bg,
        tints = listOf(HazeTint(Color(0xFF1C1C1E).copy(alpha = if (strong) 0.62f else 0.48f)), HazeTint(Color.White.copy(alpha = 0.06f), BlendMode.Overlay)),
        blurRadius = 28.dp, noiseFactor = 0.05f,
        fallbackTint = HazeTint(Color(0xFF1C1C1E).copy(alpha = 0.90f)),
    ) else HazeStyle(
        backgroundColor = bg,
        tints = listOf(HazeTint(Color.White.copy(alpha = if (strong) 0.66f else 0.52f)), HazeTint(Color.White.copy(alpha = 0.10f), BlendMode.Overlay)),
        blurRadius = 28.dp, noiseFactor = 0.04f,
        fallbackTint = HazeTint(Color.White.copy(alpha = 0.90f)),
    )
}

// ------------------------------------------------------------------ optical rim + inner sheen

private fun outlinePath(shape: Shape, size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density, shift: Float = 0f): Path {
    val p = when (val o = shape.createOutline(size, layoutDirection, density)) {
        is Outline.Rectangle -> Path().apply { addRect(o.rect) }
        is Outline.Rounded -> Path().apply { addRoundRect(o.roundRect) }
        is Outline.Generic -> Path().apply { addPath(o.path) }
    }
    if (shift != 0f) p.translate(Offset(shift, shift))
    return p
}

/**
 * Inner sheen and the directional optical rim, drawn over the glass. [boost] (0..1) brightens the rim, e.g. while a
 * key is pressed.
 */
fun Modifier.glassLight(shape: Shape, dark: Boolean, boost: () -> Float = { 0f }): Modifier = drawWithCache {
    val path = outlinePath(shape, size, layoutDirection, this)
    val sheen = Brush.verticalGradient(0f to Color.White.copy(alpha = if (dark) 0.14f else 0.18f), 0.5f to Color.White.copy(alpha = 0.03f), 1f to Color.Transparent)
    val w = 1.1.dp.toPx()
    val rimPath = outlinePath(shape, Size(size.width - w, size.height - w), layoutDirection, this, shift = w / 2)
    onDrawWithContent {
        drawContent()
        clipPath(path) { drawRect(sheen) }
        val b = boost().coerceIn(0f, 1f)
        val k = if (dark) 0.85f else 1f
        val rim = Brush.linearGradient(
            0f to Color.White.copy(alpha = (0.62f + 0.3f * b) * k),
            0.30f to Color.White.copy(alpha = (0.18f + 0.2f * b) * k),
            0.55f to Color.White.copy(alpha = 0.12f * k),
            1f to Color.White.copy(alpha = (0.26f + 0.2f * b) * k),
            start = Offset.Zero, end = Offset(size.width, size.height),
        )
        drawPath(rimPath, rim, style = Stroke(w))
    }
}

/**
 * Liquid Glass surface without live blur (cards, keys, pills): soft floating shadow, vibrant translucent tint, inner
 * sheen and optical rim. [tint] overrides the glass colour (accent-tinted keys).
 */
@Composable
fun Modifier.liquidGlassSurface(shape: Shape, tint: Color = Color.Unspecified, elevation: Dp = 10.dp, boost: () -> Float = { 0f }): Modifier {
    val dark = glassIsDark()
    val fill = if (tint != Color.Unspecified) tint else if (dark) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.58f)
    return this
        .shadow(elevation, shape, clip = false, ambientColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.14f), spotColor = Color.Black.copy(alpha = if (dark) 0.6f else 0.18f))
        .glassLight(shape, dark, boost)
        .clip(shape)
        .background(fill)
}

/** Liquid Glass with live backdrop blur of [haze] (containers: bars, search capsule). */
@Composable
fun Modifier.liquidGlassBlur(haze: HazeState, shape: Shape, strong: Boolean = false, elevation: Dp = 14.dp): Modifier {
    val dark = glassIsDark()
    val style = glassHazeStyle(strong)
    return this
        .shadow(elevation, shape, clip = false, ambientColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.16f), spotColor = Color.Black.copy(alpha = if (dark) 0.6f else 0.2f))
        .glassLight(shape, dark)
        .clip(shape)
        .hazeChild(haze, style)
}

// ------------------------------------------------------------------ AGSL lens sheen (Android 13+)

private const val LENS_SHEEN = """
uniform float2 size;
uniform float2 light;
uniform float intensity;
half4 main(float2 p) {
    float r = min(size.x, size.y) * 0.5;
    float2 core = clamp(p, float2(r, r), size - float2(r, r));
    float d = length(p - core);
    float2 uv = p / size;
    float edge = smoothstep(r - 3.0, r - 0.5, d);
    float top = smoothstep(0.62, 0.0, uv.y) * (1.0 - 0.55 * uv.x);
    float inner = 1.0 - smoothstep(r * 0.45, r, d);
    float caustic = smoothstep(0.62, 1.0, uv.y) * smoothstep(r * 0.55, r * 0.95, d);
    float glow = exp(-pow(distance(p, light) / (r * 1.25), 2.0)) * intensity;
    float a = clamp(edge * (0.28 + 0.62 * top) + top * inner * 0.10 + caustic * 0.16 + glow * 0.30, 0.0, 0.9);
    return half4(half3(a), half(a));
}
"""

@RequiresApi(33)
private class LensShader {
    val shader = RuntimeShader(LENS_SHEEN)
    val brush = ShaderBrush(shader)
}

/**
 * Lens sheen: specular rim, top highlight, bottom caustic and a glow under [light] (in px, Offset.Unspecified = top
 * left). AGSL RuntimeShader on Android 13+, nothing extra below (the optical rim already covers the basics).
 */
fun Modifier.lensSheen(shape: Shape = CircleShape, light: () -> Offset = { Offset.Unspecified }, intensity: () -> Float = { 0f }): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    return drawWithCache {
        val lens = LensShader()
        val path = outlinePath(shape, size, layoutDirection, this)
        onDrawWithContent {
            drawContent()
            val l = light().takeIf { it != Offset.Unspecified } ?: Offset(size.width * 0.25f, size.height * 0.15f)
            lens.shader.setFloatUniform("size", size.width, size.height)
            lens.shader.setFloatUniform("light", l.x, l.y)
            lens.shader.setFloatUniform("intensity", intensity().coerceIn(0f, 1f))
            clipPath(path) { drawRect(lens.brush, blendMode = BlendMode.Plus) }
        }
    }
}

// ------------------------------------------------------------------ ambient light layer

/** Low-contrast radial glow mesh behind utility screens, so glass on them catches colour and depth. */
@Composable
fun AmbientGlow(modifier: Modifier = Modifier) {
    val dark = glassIsDark()
    val a = if (dark) 1f else 0.7f
    Box(modifier.fillMaxSize().drawWithCache {
        val w = size.width
        val h = size.height
        val blobs = listOf(
            Triple(Offset(w * 0.15f, h * 0.12f), w * 0.85f, Color(0xFF3B6FF5).copy(alpha = (if (dark) 0.30f else 0.20f) * a)),
            Triple(Offset(w * 0.95f, h * 0.38f), w * 0.80f, Color(0xFF9B5CF6).copy(alpha = (if (dark) 0.24f else 0.16f) * a)),
            Triple(Offset(w * 0.25f, h * 0.78f), w * 0.90f, Color(0xFF1FB8C9).copy(alpha = (if (dark) 0.20f else 0.14f) * a)),
            Triple(Offset(w * 0.85f, h * 0.95f), w * 0.70f, Color(0xFFF5844C).copy(alpha = (if (dark) 0.14f else 0.10f) * a)),
        ).map { (c, r, col) -> Brush.radialGradient(listOf(col, Color.Transparent), center = c, radius = r) }
        onDrawBehind { blobs.forEach { drawRect(it) } }
    })
}

// ------------------------------------------------------------------ screen scaffold (scroll-under top bar)

/**
 * Screen with a top bar. Pixel: the bar stacked above the content, exactly as before. iOS: content runs edge to edge
 * and scrolls *under* a floating Liquid Glass bar that blurs it live; [LocalTopInset] tells lists where to start.
 * [ambient] adds the soft light layer behind utility screens; [floatingBar] keeps the bar area itself transparent
 * (its own controls are glass, e.g. the search capsule) instead of a full-width frosted bar.
 */
@Composable
fun GlassScreen(topBar: @Composable ColumnScope.() -> Unit, ambient: Boolean = false, floatingBar: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    if (!isIos()) {
        Column(Modifier.fillMaxSize()) {
            topBar()
            content()
        }
        return
    }
    val haze = remember { HazeState() }
    val density = LocalDensity.current
    var barHeight by remember { mutableStateOf(0.dp) }
    val dark = glassIsDark()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().haze(haze)) {
            if (ambient) AmbientGlow()
            CompositionLocalProvider(LocalTopInset provides barHeight, LocalScreenHaze provides haze) {
                Column(Modifier.fillMaxSize()) { content() }
            }
        }
        val bar = Modifier.fillMaxWidth().onSizeChanged { barHeight = with(density) { it.height.toDp() } }
        CompositionLocalProvider(LocalScreenHaze provides haze) {
            Column(
                if (floatingBar) bar
                else bar.hazeChild(haze, glassHazeStyle()).drawBehind {
                    // Hairline under the bar and a faint top light: the bar edge stays crisp over bright posters.
                    drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) 0.05f else 0.25f), Color.Transparent)))
                    drawLine(Color.White.copy(alpha = if (dark) 0.14f else 0.6f), Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1f)
                    drawLine(Color.Black.copy(alpha = if (dark) 0.4f else 0.08f), Offset(0f, size.height), Offset(size.width, size.height), 1f)
                },
            ) { topBar() }
        }
    }
}

// ------------------------------------------------------------------ liquid keys (remote)

/**
 * Liquid key: a glass lens (circle or capsule) with liquid touch physics. Press compresses it to 0.93 with a spring
 * bounce-back, brightens its rim and lights a radial inner glow under the finger, with a crisp haptic tick.
 * [plain] drops the key's own glass (keys sitting inside a larger glass ring, like the D-pad arrows).
 */
@Composable
fun LiquidKey(
    description: String, size: Dp, onClick: () -> Unit, modifier: Modifier = Modifier, shape: Shape = CircleShape,
    primary: Boolean = false, plain: Boolean = false, sheen: Boolean = false, content: @Composable BoxScope.() -> Unit,
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val glow = remember { Animatable(0f) }
    var touch by remember { mutableStateOf(Offset.Unspecified) }
    val cs = MaterialTheme.colorScheme
    val dark = glassIsDark()
    val glassMod = when {
        plain -> Modifier.clip(shape)
        primary -> Modifier.liquidGlassSurface(shape, tint = cs.primary.copy(alpha = if (dark) 0.78f else 0.86f), elevation = 14.dp, boost = { glow.value })
        else -> Modifier.liquidGlassSurface(shape, elevation = 8.dp, boost = { glow.value })
    }
    Box(
        modifier.size(size)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .then(glassMod)
            .then(if (sheen) Modifier.lensSheen(shape, light = { touch }, intensity = { glow.value }) else Modifier)
            .drawWithContent {
                drawContent()
                val g = glow.value
                if (g > 0.01f && touch != Offset.Unspecified) {
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = (if (dark) 0.30f else 0.45f) * g), Color.Transparent),
                        center = touch, radius = this.size.minDimension * 0.75f), radius = this.size.minDimension * 0.75f, center = touch)
                }
            }
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = { at ->
                        touch = at
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        scope.launch { scale.animateTo(0.93f, spring(dampingRatio = 0.7f, stiffness = 900f)) }
                        scope.launch { glow.animateTo(1f, tween(70)) }
                        tryAwaitRelease()
                        scope.launch { scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) }
                        scope.launch { glow.animateTo(0f, tween(380)) }
                    },
                    onTap = { onClick() },
                )
            }
            .semantics {
                role = Role.Button
                contentDescription = description
                onClick { onClick(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (primary) Color.White else cs.onSurface) { content() }
    }
}

// ------------------------------------------------------------------ modals

/**
 * Frosted window background on Android 12+ (cross-window blur): the dialog's own window blurs what is behind it,
 * clipped to its rounded card. No-op on older Android or when the device turns cross-window blur off.
 */
@Composable
fun GlassWindowBlur(cornerRadius: Dp, blurRadius: Dp = 48.dp, tint: Color, behind: Boolean = false) {
    val view = LocalView.current
    val density = LocalDensity.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null && Build.VERSION.SDK_INT >= 31) {
            val wm = window.context.getSystemService(WindowManager::class.java)
            if (wm?.isCrossWindowBlurEnabled == true) {
                if (behind) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    window.attributes = window.attributes.apply { blurBehindRadius = with(density) { 20.dp.roundToPx() } }
                } else {
                    window.setBackgroundDrawable(GradientDrawable().apply {
                        setCornerRadius(with(density) { cornerRadius.toPx() })
                        setColor(android.graphics.Color.argb((tint.alpha * 255).toInt(), (tint.red * 255).toInt(), (tint.green * 255).toInt(), (tint.blue * 255).toInt()))
                    })
                    window.setBackgroundBlurRadius(with(density) { blurRadius.roundToPx() })
                }
            }
        }
        onDispose { }
    }
}

/**
 * AlertDialog for both styles. Pixel: the Material 3 AlertDialog unchanged. iOS: a frosted Liquid Glass card (window
 * blur on Android 12+, a luminous translucent card below) that scales and fades in, buttons in a trailing row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StyledAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    if (!isIos()) {
        androidx.compose.material3.AlertDialog(onDismissRequest = onDismissRequest, confirmButton = confirmButton, modifier = modifier,
            dismissButton = dismissButton, icon = icon, title = title, text = text, properties = properties)
        return
    }
    val dark = glassIsDark()
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    val glassTint = if (dark) Color(0xFF1C1C1E).copy(alpha = 0.72f) else Color.White.copy(alpha = 0.74f)
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 520f)) }
    BasicAlertDialog(onDismissRequest = onDismissRequest, modifier = modifier, properties = properties) {
        GlassWindowBlur(28.dp, tint = glassTint.copy(alpha = 0.35f))
        Column(
            Modifier.widthIn(min = 280.dp, max = 520.dp).fillMaxWidth()
                .graphicsLayer { val s = 0.9f + 0.1f * appear.value; scaleX = s; scaleY = s; alpha = appear.value.coerceIn(0f, 1f) }
                .liquidGlassSurface(shape, tint = glassTint, elevation = 24.dp)
                .padding(24.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides cs.onSurface) {
                icon?.let { Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp)) { CompositionLocalProvider(LocalContentColor provides cs.primary) { it() } } }
                title?.let { Box(Modifier.padding(bottom = 12.dp)) { ProvideTextStyle(MaterialTheme.typography.titleLarge) { it() } } }
                text?.let { Box(Modifier.padding(bottom = 20.dp)) { ProvideTextStyle(MaterialTheme.typography.bodyMedium) { CompositionLocalProvider(LocalContentColor provides cs.onSurfaceVariant) { it() } } } }
                androidx.compose.foundation.layout.Row(Modifier.align(Alignment.End), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/** Bottom sheet for both styles: Material (Pixel) or a frosted Liquid Glass sheet (iOS). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StyledBottomSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (!isIos()) {
        ModalBottomSheet(onDismissRequest = onDismissRequest, content = content)
        return
    }
    val dark = glassIsDark()
    val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = if (dark) Color(0xFF1C1C1E).copy(alpha = 0.80f) else Color.White.copy(alpha = 0.82f),
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.25f),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 38.dp, height = 5.dp).clip(RoundedCornerShape(50))
                .background(if (dark) Color.White.copy(alpha = 0.32f) else Color.Black.copy(alpha = 0.18f)))
        },
    ) {
        // Background behind the sheet frosts on Android 12+; the sheet keeps the glass rim and sheen.
        GlassWindowBlur(30.dp, tint = Color.Transparent, behind = true)
        Column(Modifier.fillMaxWidth().glassLight(shape, dark)) { content() }
    }
}

// ------------------------------------------------------------------ pills and search capsule

/** Filter pill: Material FilterChip (Pixel) or a glass pill, accent-tinted when selected (iOS). */
@Composable
fun StyledFilterChip(selected: Boolean, onClick: () -> Unit, label: String, enabled: Boolean = true) {
    if (!isIos()) {
        FilterChip(selected = selected, onClick = onClick, enabled = enabled, label = { Text(label) })
        return
    }
    val cs = MaterialTheme.colorScheme
    LiquidKey(label, size = Dp.Unspecified, onClick = { if (enabled) onClick() }, shape = RoundedCornerShape(50),
        modifier = Modifier.padding(vertical = 4.dp)) {
        if (selected) Box(Modifier.matchParentSize().background(cs.primary.copy(alpha = 0.14f)))
        Text(label, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge,
            color = when { !enabled -> cs.onSurfaceVariant.copy(alpha = 0.5f); selected -> cs.primary; else -> cs.onSurface })
    }
}

/**
 * Floating Liquid Glass search capsule (iOS): live-blurs the results scrolling under it, search glyph, clear button.
 */
@Composable
fun GlassSearchField(value: String, onValueChange: (String) -> Unit, hint: String) {
    val cs = MaterialTheme.colorScheme
    val haze = LocalScreenHaze.current
    val shape = RoundedCornerShape(50)
    androidx.compose.foundation.layout.Row(
        Modifier.statusBarsPaddingCompat().padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().height50()
            .then(if (haze != null) Modifier.liquidGlassBlur(haze, shape) else Modifier.liquidGlassSurface(shape))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            if (value.isEmpty()) Text(hint, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            androidx.compose.foundation.text.BasicTextField(
                value = value, onValueChange = onValueChange, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Outlined.Cancel, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
        }
    }
}

private fun Modifier.height50() = this.then(Modifier.size(width = Dp.Unspecified, height = 50.dp))

@Composable
private fun Modifier.statusBarsPaddingCompat(): Modifier = this.then(Modifier.windowInsetsPadding(WindowInsets.statusBars))

/**
 * Circular Liquid Glass D-pad (iOS): one sculpted glass ring holding four arrow zones (touch glow and spring, no own
 * glass) around an accent glass lens for OK with the AGSL lens sheen.
 */
@Composable
fun GlassDpad(up: () -> Unit, down: () -> Unit, left: () -> Unit, right: () -> Unit, ok: () -> Unit, labels: List<String>, okLabel: String) {
    val ring = 236.dp
    Box(Modifier.size(ring).liquidGlassSurface(CircleShape, elevation = 18.dp).lensSheen(CircleShape), contentAlignment = Alignment.Center) {
        val arrow = 70.dp
        LiquidKey(labels[0], arrow, up, Modifier.align(Alignment.TopCenter).padding(top = 6.dp), plain = true) {
            Icon(Icons.Outlined.KeyboardArrowUp, null, Modifier.size(30.dp))
        }
        LiquidKey(labels[1], arrow, down, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), plain = true) {
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(30.dp))
        }
        LiquidKey(labels[2], arrow, left, Modifier.align(Alignment.CenterStart).padding(start = 6.dp), plain = true) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, null, Modifier.size(30.dp))
        }
        LiquidKey(labels[3], arrow, right, Modifier.align(Alignment.CenterEnd).padding(end = 6.dp), plain = true) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(30.dp))
        }
        LiquidKey(okLabel, 92.dp, ok, primary = true, sheen = true) {
            Text(okLabel, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
    }
}
