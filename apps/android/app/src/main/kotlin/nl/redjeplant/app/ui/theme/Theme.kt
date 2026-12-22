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
    primary = Color(0xFF17512F),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFEEF3EA),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF12241A),
    onSurface = Color(0xFF12241A),
    onSurfaceVariant = Color(0xFF4E6155),
    error = Color(0xFFA8400F),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8BD3A0),
    onPrimary = Color(0xFF0B2014),
    background = Color(0xFF0A1A11),
    surface = Color(0xFF13291C),
    onBackground = Color(0xFFE9F1EA),
    onSurface = Color(0xFFE9F1EA),
    onSurfaceVariant = Color(0xFFA2B6A8),
    error = Color(0xFFFF9F73),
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
