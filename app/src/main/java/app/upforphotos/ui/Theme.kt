package app.upforphotos.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.upforphotos.R

enum class Brightness(@StringRes val label: Int) {
    SYSTEM(R.string.brightness_system), LIGHT(R.string.brightness_light), DARK(R.string.brightness_dark);

    @Composable
    fun isDark() = if (this == SYSTEM) isSystemInDarkTheme() else this == DARK
}

/** Accent colours for both brightnesses and the background at night; everything else is mixed from them. */
enum class ColorProfile(
    @StringRes val label: Int, @DrawableRes val logo: Int,
    private val onLight: Color, private val onDark: Color, private val night: Color,
) {
    PRISM(R.string.profile_prism, R.drawable.logo_prism, Color(0xFF2B4FC4), Color(0xFF8FB4FF), Color(0xFF0B1026)),
    VIOLET(R.string.profile_violet, R.drawable.logo_violet, Color(0xFF6D28D9), Color(0xFFC8A2FF), Color(0xFF130A22)),
    LAGOON(R.string.profile_lagoon, R.drawable.logo_lagoon, Color(0xFF00696E), Color(0xFF4FD8CF), Color(0xFF04161B)),
    EMBER(R.string.profile_ember, R.drawable.logo_ember, Color(0xFFA83A00), Color(0xFFFFB07A), Color(0xFF1A0E08));

    fun colors(dark: Boolean): ColorScheme = if (dark) dark() else light()

    private fun light(): ColorScheme {
        fun tint(amount: Float) = lerp(Color.White, onLight, amount)
        val text = lerp(Color(0xFF15161C), onLight, 0.08f)
        val dim = lerp(Color(0xFF4B4D57), onLight, 0.12f)
        val strong = lerp(onLight, Color.Black, 0.55f)
        return lightColorScheme(
            primary = onLight, onPrimary = Color.White, primaryContainer = tint(0.17f), onPrimaryContainer = strong,
            secondary = onLight, onSecondary = Color.White, secondaryContainer = tint(0.17f), onSecondaryContainer = strong,
            tertiary = onLight, onTertiary = Color.White, tertiaryContainer = tint(0.17f), onTertiaryContainer = strong,
            background = tint(0.03f), onBackground = text, surface = tint(0.03f), onSurface = text,
            surfaceVariant = tint(0.11f), onSurfaceVariant = dim, surfaceTint = onLight,
            surfaceBright = tint(0.03f), surfaceDim = tint(0.14f), surfaceContainerLowest = Color.White,
            surfaceContainerLow = tint(0.05f), surfaceContainer = tint(0.08f), surfaceContainerHigh = tint(0.08f),
            surfaceContainerHighest = tint(0.10f), outline = lerp(dim, Color.White, 0.25f), outlineVariant = tint(0.25f),
        )
    }

    private fun dark(): ColorScheme {
        fun tint(amount: Float) = lerp(night, onDark, amount)
        val text = lerp(Color.White, onDark, 0.12f)
        val dim = lerp(Color(0xFFBFC2CC), onDark, 0.15f)
        val pale = lerp(Color.White, onDark, 0.25f)
        return darkColorScheme(
            primary = onDark, onPrimary = night, primaryContainer = tint(0.24f), onPrimaryContainer = pale,
            secondary = onDark, onSecondary = night, secondaryContainer = tint(0.24f), onSecondaryContainer = pale,
            tertiary = onDark, onTertiary = night, tertiaryContainer = tint(0.24f), onTertiaryContainer = pale,
            background = night, onBackground = text, surface = night, onSurface = text,
            surfaceVariant = tint(0.11f), onSurfaceVariant = dim, surfaceTint = onDark,
            surfaceBright = tint(0.16f), surfaceDim = night, surfaceContainerLowest = lerp(night, Color.Black, 0.3f),
            surfaceContainerLow = tint(0.04f), surfaceContainer = tint(0.06f), surfaceContainerHigh = tint(0.10f),
            surfaceContainerHighest = tint(0.11f), outline = lerp(dim, night, 0.35f), outlineVariant = tint(0.25f),
        )
    }
}

@Composable
fun UpTheme(
    brightness: Brightness = Brightness.SYSTEM,
    profile: ColorProfile = ColorProfile.PRISM,
    content: @Composable () -> Unit,
) {
    val dark = brightness.isDark()
    MaterialTheme(colorScheme = remember(profile, dark) { profile.colors(dark) }, content = content)
}
