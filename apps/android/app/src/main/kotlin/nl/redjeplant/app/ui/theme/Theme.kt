package nl.redjeplant.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import nl.redjeplant.app.R

/** The colour roles of docs/design/drawn-plants.md; values come from shared/design-tokens at build time. */
@Immutable
class RjpColours(
    val primary: Color,
    val onPrimary: Color,
    /** The ground of most screens, and the darker [floor] that pots stand on. */
    val background: Color,
    val floor: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    /** Toxic, or needs attention. */
    val warning: Color,
    /** What is due today. */
    val accent: Color,
    val onAccent: Color,
    /** The ground of one plant's page. */
    val stage: Color,
    val stageFloor: Color,
    /** The shelf in My plants. */
    val shelf: Color,
    val onShelf: Color,
)

private val LocalRjpColours = staticCompositionLocalOf<RjpColours> { error("no theme") }

object Rjp {
    val colours: RjpColours
        @Composable get() = LocalRjpColours.current
}

private val RethinkSans = FontFamily(
    Font(R.font.rethink_sans_regular, FontWeight.Normal),
    Font(R.font.rethink_sans_semibold, FontWeight.SemiBold),
    Font(R.font.rethink_sans_bold, FontWeight.Bold),
    Font(R.font.rethink_sans_extrabold, FontWeight.ExtraBold),
)

private fun heading(size: Int, line: Int, spacing: Double) = TextStyle(
    fontFamily = RethinkSans, fontWeight = FontWeight.ExtraBold, fontSize = size.sp, lineHeight = line.sp,
    letterSpacing = spacing.em, lineBreak = LineBreak.Heading, hyphens = Hyphens.Auto,
)

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = RethinkSans, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val Type = Typography(
    displayLarge = heading(54, 52, -0.05),
    displayMedium = heading(46, 45, -0.045),
    displaySmall = heading(38, 38, -0.045),
    headlineLarge = heading(34, 35, -0.04),
    headlineMedium = heading(29, 31, -0.04),
    headlineSmall = heading(26, 28, -0.035),
    titleLarge = heading(21, 24, -0.02),
    titleMedium = text(18, 22, FontWeight.Bold),
    titleSmall = text(17, 22, FontWeight.Bold),
    bodyLarge = text(17, 25),
    bodyMedium = text(16, 22),
    bodySmall = text(15, 21),
    labelLarge = text(17, 22, FontWeight.Bold),
    labelMedium = text(15, 20, FontWeight.SemiBold),
    labelSmall = text(14, 18, FontWeight.SemiBold),
)

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(22.dp),
)

@Composable
fun RedJePlantTheme(content: @Composable () -> Unit) {
    val c = RjpColours(
        primary = colorResource(R.color.rjp_primary),
        onPrimary = colorResource(R.color.rjp_on_primary),
        background = colorResource(R.color.rjp_background),
        floor = colorResource(R.color.rjp_floor),
        surface = colorResource(R.color.rjp_surface),
        text = colorResource(R.color.rjp_text),
        muted = colorResource(R.color.rjp_text_muted),
        warning = colorResource(R.color.rjp_warning),
        accent = colorResource(R.color.rjp_accent),
        onAccent = colorResource(R.color.rjp_on_accent),
        stage = colorResource(R.color.rjp_stage),
        stageFloor = colorResource(R.color.rjp_stage_floor),
        shelf = colorResource(R.color.rjp_shelf),
        onShelf = colorResource(R.color.rjp_on_shelf),
    )
    val base = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.primary, onPrimary = c.onPrimary, primaryContainer = c.floor, onPrimaryContainer = c.text,
        secondary = c.primary, onSecondary = c.onPrimary, secondaryContainer = c.background, onSecondaryContainer = c.text,
        background = c.background, onBackground = c.text, surface = c.surface, onSurface = c.text, onSurfaceVariant = c.muted,
        surfaceVariant = c.floor, surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface,
        surfaceContainerLow = c.surface, surfaceTint = c.surface, inverseSurface = c.text, inverseOnSurface = c.background,
        inversePrimary = c.background, error = c.warning, onError = c.background, outline = c.muted, outlineVariant = c.text.copy(alpha = 0.18f),
    )
    CompositionLocalProvider(LocalRjpColours provides c) {
        MaterialTheme(colorScheme = scheme, typography = Type, shapes = Corners, content = content)
    }
}
