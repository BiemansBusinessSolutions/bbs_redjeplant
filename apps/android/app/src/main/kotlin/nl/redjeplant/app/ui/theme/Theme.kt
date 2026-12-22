package nl.redjeplant.app.ui.theme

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

// Colours from shared/design-tokens/tokens.json.
private val Light = lightColorScheme(
    primary = Color(0xFF2A1240),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFE4DAFA),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF2A1240),
    onSurface = Color(0xFF2A1240),
    onSurfaceVariant = Color(0xFF5B4774),
    error = Color(0xFFAD2A0C),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFE4DAFA),
    onPrimary = Color(0xFF2A1240),
    background = Color(0xFF33205A),
    surface = Color(0xFF472F78),
    onBackground = Color(0xFFF6F0FF),
    onSurface = Color(0xFFF6F0FF),
    onSurfaceVariant = Color(0xFFCDBDE8),
    error = Color(0xFFFFB59E),
)

/** The brand colours by default; Material You colours only when the user turns them on (a later setting). */
@Composable
fun RedJePlantTheme(dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(LocalContext.current) else dynamicLightColorScheme(LocalContext.current)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = colors, content = content)
}
