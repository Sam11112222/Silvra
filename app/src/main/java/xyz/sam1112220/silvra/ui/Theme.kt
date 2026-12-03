package xyz.sam1112220.silvra.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.LocalIndication
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/*
 * Silvra Material 3 colour tokens. This is the only place colour values are defined; every screen (OOBE included)
 * uses MaterialTheme.colorScheme roles, so text, icons, fields and cards stay legible in light and dark mode.
 */
private val SilvraLight = lightColorScheme(
    primary = Color(0xFF3D5A8F), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD7E2FF), onPrimaryContainer = Color(0xFF001A42),
    secondary = Color(0xFF565E71), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDAE2F9), onSecondaryContainer = Color(0xFF131C2B),
    tertiary = Color(0xFF715573), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFBD7FC), onTertiaryContainer = Color(0xFF29132D),
    error = Color(0xFFBA1A1A), onError = Color(0xFFFFFFFF), errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF9F9FF), onBackground = Color(0xFF191C20),
    surface = Color(0xFFF9F9FF), onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC), onSurfaceVariant = Color(0xFF44474E),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF3F3FA), surfaceContainer = Color(0xFFEDEDF4),
    surfaceContainerHigh = Color(0xFFE7E8EE), surfaceContainerHighest = Color(0xFFE2E2E9),
    outline = Color(0xFF74777F), outlineVariant = Color(0xFFC4C6D0),
    inverseSurface = Color(0xFF2E3036), inverseOnSurface = Color(0xFFF0F0F7), inversePrimary = Color(0xFFADC6FF),
)

private val SilvraDark = darkColorScheme(
    primary = Color(0xFFADC6FF), onPrimary = Color(0xFF0B2E5E),
    primaryContainer = Color(0xFF244476), onPrimaryContainer = Color(0xFFD7E2FF),
    secondary = Color(0xFFBEC6DC), onSecondary = Color(0xFF283141),
    secondaryContainer = Color(0xFF3E4759), onSecondaryContainer = Color(0xFFDAE2F9),
    tertiary = Color(0xFFDDBCE0), onTertiary = Color(0xFF3F2844),
    tertiaryContainer = Color(0xFF573E5B), onTertiaryContainer = Color(0xFFFBD7FC),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF111318), onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318), onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF44474E), onSurfaceVariant = Color(0xFFC4C6D0),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF191C20), surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F), surfaceContainerHighest = Color(0xFF33353A),
    outline = Color(0xFF8E9099), outlineVariant = Color(0xFF44474E),
    inverseSurface = Color(0xFFE2E2E9), inverseOnSurface = Color(0xFF2E3036), inversePrimary = Color(0xFF3D5A8F),
)

/** iOS-style press highlight for the Material buttons that keep their own feedback: a faint, quick tint. */
private val IosHighlight = RippleAlpha(pressedAlpha = 0.10f, focusedAlpha = 0.06f, draggedAlpha = 0.08f, hoveredAlpha = 0.04f)

/**
 * Silvra theme. Wraps everything in a Surface bound to background / onBackground, so content outside a Scaffold
 * (the first-launch screens) gets the right content colour in dark mode, and keeps the status / navigation bar icons
 * readable against it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SilvraTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = LocalContext.current
    // 软件设计风格: Pixel (Material You, dynamic tonal colours) or iOS 27 (system colours, Liquid Glass, no ripple).
    val style by Design.style.collectAsState()
    val ios = style == DesignStyle.IOS
    val scheme = when {
        ios -> if (dark) IosDark else IosLight
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
        dark -> SilvraDark
        else -> SilvraLight
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme, shapes = if (ios) IosShapes else MaterialTheme.shapes, typography = if (ios) IosTypography else MaterialTheme.typography) {
        CompositionLocalProvider(
            LocalDesign provides style,
            // iOS: spring press-scale instead of the Android ripple on rows and cards; Material keeps its ripple.
            LocalIndication provides if (ios) PressScaleIndication else LocalIndication.current,
            LocalRippleConfiguration provides if (ios) RippleConfiguration(color = scheme.onSurface, rippleAlpha = IosHighlight) else LocalRippleConfiguration.current,
        ) {
            Surface(Modifier.fillMaxSize(), color = scheme.background, contentColor = scheme.onBackground) { content() }
        }
    }
}
