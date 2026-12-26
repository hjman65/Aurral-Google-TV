package com.aurral.tv.ui

import com.aurral.tv.core.accentOf
import com.aurral.tv.core.AURRAL_GREEN
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme
import com.aurral.tv.core.DARK_SURFACE_HIGH
import com.aurral.tv.core.LIGHT_SURFACE_HIGH
import com.aurral.tv.data.AppBackground
import com.aurral.tv.data.Appearance
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.Session
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.ui.nav.Navigator

/** A 0xRRGGBB color, with nothing showing through it. */
internal fun opaque(rgb: Int) = Color(0xFF000000.toInt() or rgb)

/** The app's colors: Aurral's near-black or a light counterpart, and the primary color, both picked in Settings. */
object AurralColors {
    // State, so whatever is drawn in these follows a new choice at once.
    var light by mutableStateOf(false)
        private set
    private var accent by mutableStateOf(accentOf(AURRAL_GREEN))
    /** Pure black or white behind everything. */
    private var pure by mutableStateOf(false)

    fun use(look: Appearance) {
        light = look.light
        pure = look.background == AppBackground.PURE
        accent = accentOf(look.accent ?: AURRAL_GREEN, look.light)
    }

    private fun pick(dark: Int, light: Int) = opaque(if (this.light) light else dark)

    /** The primary color as 0xRRGGBB. */
    val accentRgb get() = accent.main
    val Brand get() = opaque(accent.main)
    val BrandStrong get() = opaque(accent.strong)
    /** Text and icons on top of [Brand]. */
    val OnBrand get() = opaque(accent.on)
    /** Something finished well. Green whatever the primary color, which may be red. */
    val Success get() = pick(0x84CC16, 0x4D7C0F)
    val Background get() = if (pure) pick(0x000000, 0xFFFFFF) else pick(0x0A0A0A, 0xF8F8F8)
    val Surface get() = pick(0x161616, 0xEEEEEE)
    val SurfaceHigh get() = pick(DARK_SURFACE_HIGH, LIGHT_SURFACE_HIGH)
    /** Behind rows and cards, selected or not: nothing, so the page's background shows through. An outline marks the selected one. */
    val Clear get() = androidx.compose.ui.graphics.Color.Transparent
    val Text get() = pick(0xFFFFFF, 0x111111)
    val Subtle get() = pick(0xB3B3B3, 0x4A4A4A)
    val Tertiary get() = pick(0x7A7A7A, 0x6B6B6B)
    val Error get() = pick(0xF87171, 0xB91C1C)
    val Warning get() = pick(0xF59E0B, 0xB45309)
}

private fun darkColors() = darkColorScheme(
    primary = AurralColors.Brand,
    onPrimary = AurralColors.OnBrand,
    primaryContainer = AurralColors.Brand,
    onPrimaryContainer = AurralColors.OnBrand,
    secondary = AurralColors.BrandStrong,
    onSecondary = Color.Black,
    background = AurralColors.Background,
    onBackground = AurralColors.Text,
    surface = AurralColors.Surface,
    onSurface = AurralColors.Text,
    surfaceVariant = AurralColors.SurfaceHigh,
    onSurfaceVariant = AurralColors.Subtle,
    inverseSurface = Color.White,
    inverseOnSurface = Color.Black,
    border = AurralColors.Brand,
    error = AurralColors.Error,
)

private fun lightColors() = lightColorScheme(
    primary = AurralColors.Brand,
    onPrimary = AurralColors.OnBrand,
    primaryContainer = AurralColors.Brand,
    onPrimaryContainer = AurralColors.OnBrand,
    secondary = AurralColors.BrandStrong,
    onSecondary = Color.White,
    background = AurralColors.Background,
    onBackground = AurralColors.Text,
    surface = AurralColors.Surface,
    onSurface = AurralColors.Text,
    surfaceVariant = AurralColors.SurfaceHigh,
    onSurfaceVariant = AurralColors.Subtle,
    inverseSurface = AurralColors.Text,
    inverseOnSurface = AurralColors.Background,
    border = AurralColors.Brand,
    error = AurralColors.Error,
    // The pill behind the tab showing.
    secondaryContainer = AurralColors.SurfaceHigh,
    onSecondaryContainer = AurralColors.Text,
)

private val typography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, lineHeight = 46.sp),
    headlineMedium = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, lineHeight = 30.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
)

@Composable
fun AurralTheme(look: Appearance, content: @Composable () -> Unit) {
    SideEffect { AurralColors.use(look) }
    val colors = remember(AurralColors.Brand, AurralColors.light, AurralColors.Background) { if (AurralColors.light) lightColors() else darkColors() }
    MaterialTheme(colorScheme = colors, typography = typography) {
        // TV Material's default content colour is black, which leaves any Text
        // without its own colour invisible on the dark background.
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.tv.material3.LocalContentColor provides AurralColors.Text,
            content = content,
        )
    }
}

val LocalApp = staticCompositionLocalOf<AurralTvApp> { error("No app") }
val LocalApi = staticCompositionLocalOf<AurralApi> { error("Signed out") }
val LocalSession = staticCompositionLocalOf<Session> { error("Signed out") }
val LocalPlayer = staticCompositionLocalOf<PlayerController> { error("No player") }
val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No navigator") }
