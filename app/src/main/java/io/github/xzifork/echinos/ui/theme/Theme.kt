package io.github.xzifork.echinos.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix

private val LocalEchinosColors = staticCompositionLocalOf { LightEchinosColors }
private val LocalEchinosType = staticCompositionLocalOf { DefaultEchinosType }

private val LightColorScheme = LightEchinosColors.toColorScheme(dark = false, inverseAccent = DarkEchinosColors.accent)
private val DarkColorScheme = DarkEchinosColors.toColorScheme(dark = true, inverseAccent = LightEchinosColors.accent)
private val Typography = DefaultEchinosType.toTypography()

/**
 * App theme ("Within Reach"): fixed colours (no dynamic colour), the phone's own font, light and dark following the
 * system by default. Provides [EchinosTheme.colors] and [EchinosTheme.type], and the same tokens mapped onto
 * Material 3's colour scheme, typography and shapes.
 */
@Composable
fun EchinosTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkEchinosColors else LightEchinosColors
    CompositionLocalProvider(
        LocalEchinosColors provides colors,
        LocalEchinosType provides DefaultEchinosType,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography = Typography,
            shapes = EchinosMaterialShapes,
            content = content,
        )
    }
}

/** The current theme's tokens. */
object EchinosTheme {
    val colors: EchinosColors
        @Composable @ReadOnlyComposable get() = LocalEchinosColors.current

    val type: EchinosType
        @Composable @ReadOnlyComposable get() = LocalEchinosType.current

    /**
     * The colour filter for receipt images: none in light mode, about 90 % brightness in dark mode, so no large
     * block of pure white glares on a dark screen.
     */
    val imageColorFilter: ColorFilter?
        @Composable @ReadOnlyComposable get() = imageColorFilter(colors.imageDim)
}

/** A brightness filter for [dim] (1 = unchanged), or null when nothing changes. */
internal fun imageColorFilter(dim: Float): ColorFilter? =
    if (dim >= 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(dim, dim, dim, 1f) })
