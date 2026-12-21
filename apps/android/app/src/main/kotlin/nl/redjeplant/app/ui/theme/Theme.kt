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
    primary = Color(0xFF1F4D2B),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFF7F5F0),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1C1F1D),
    onSurface = Color(0xFF1C1F1D),
    onSurfaceVariant = Color(0xFF5A635D),
    error = Color(0xFFA64B17),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7FBF8E),
    onPrimary = Color(0xFF0F1A13),
    background = Color(0xFF0F1A13),
    surface = Color(0xFF16251B),
    onBackground = Color(0xFFE8EDE9),
    onSurface = Color(0xFFE8EDE9),
    onSurfaceVariant = Color(0xFFA3B0A7),
    error = Color(0xFFF0A070),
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
