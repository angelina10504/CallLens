package com.rdxindia.calltrack.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The app's Material 3 theme: colours and typography. Every screen is wrapped in
 * [CallTrackTheme], which is what lets a Composable write `MaterialTheme.colorScheme.primary`
 * instead of hard-coding a hex value.
 *
 * HOW IT FITS
 * -----------
 * MainActivity wraps the whole UI in it exactly once.
 *
 * KOTLIN/COMPOSE NOTE — `@Composable`
 * -----------------------------------
 * A @Composable function *describes* UI rather than building and returning it. It can
 * only be called from another @Composable. Compose re-invokes these functions when the
 * data they read changes ("recomposition") — so treat them as cheap, side-effect-free
 * descriptions, never as a place to start work.
 *
 * TODO: These are placeholder colours. Swap in the company palette — the semantic
 *  meanings below (danger = unreturned) are used by the screens, so keep those roles.
 */

// Semantic colours for call outcomes. Named by MEANING, not by hue, so that changing
// the palette later does not require touching any screen.
val CallReturnedGreen = Color(0xFF2E7D32)
val CallUnreturnedRed = Color(0xFFC62828)
val CallMissedAmber = Color(0xFFEF6C00)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1565C0),
    secondary = Color(0xFF37474F),
    error = CallUnreturnedRed
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF90CAF9),
    secondary = Color(0xFFB0BEC5),
    error = Color(0xFFEF9A9A)
)

@Composable
fun CallTrackTheme(
    // KOTLIN NOTE — default argument calling a function: `isSystemInDarkTheme()` is
    // evaluated at each call site that omits the parameter, not once at class load.
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** "Material You" wallpaper-derived colours. Android 12+ only. */
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            // LocalContext is Compose's ambient context — no need to pass one in.
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        // Material 3 defaults are good; override here if the company has a type scale.
        typography = Typography(),
        content = content
    )
}
