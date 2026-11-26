package dev.vibetools.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Light = lightColorScheme(
    primary = Color(0xFF3F5AA8), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE1FF), onPrimaryContainer = Color(0xFF00164E),
    secondaryContainer = Color(0xFFDDE1F9), surface = Color(0xFFFAF8FF), background = Color(0xFFFAF8FF),
    surfaceVariant = Color(0xFFE3E1EC), onSurfaceVariant = Color(0xFF45464F), outline = Color(0xFF767680),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFB4C5FF), onPrimary = Color(0xFF0F2B78),
    primaryContainer = Color(0xFF284190), onPrimaryContainer = Color(0xFFDCE1FF),
    secondaryContainer = Color(0xFF424659), surface = Color(0xFF121318), background = Color(0xFF121318),
    surfaceVariant = Color(0xFF45464F), onSurfaceVariant = Color(0xFFC6C6D0), outline = Color(0xFF90909A),
)

/** mode: system | light | dark. На Android 12+ можно брать цвета из обоев (Material You). */
@Composable
fun VibeTheme(mode: String, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val ctx = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
