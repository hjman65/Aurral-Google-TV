package com.aurral.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.Session
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.ui.nav.Navigator

/** Aurral's palette: its lime on near-black, as the web app's dark theme. */
object AurralColors {
    val Brand = Color(0xFF84CC16)
    val BrandStrong = Color(0xFFA3E635)
    val Background = Color(0xFF0A0A0A)
    val Surface = Color(0xFF161616)
    val SurfaceHigh = Color(0xFF242424)
    val Text = Color(0xFFFFFFFF)
    val Subtle = Color(0xFFB3B3B3)
    val Tertiary = Color(0xFF7A7A7A)
    val Error = Color(0xFFF87171)
    val Warning = Color(0xFFF59E0B)
}

private val colors = darkColorScheme(
    primary = AurralColors.Brand,
    onPrimary = Color.Black,
    primaryContainer = AurralColors.Brand,
    onPrimaryContainer = Color.Black,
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
fun AurralTheme(content: @Composable () -> Unit) {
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
