package com.aurral.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.aurral.tv.core.AURRAL_GREEN
import com.aurral.tv.core.SliderColor
import com.aurral.tv.core.accentOf
import com.aurral.tv.core.colorCode
import com.aurral.tv.core.parseColorCode
import com.aurral.tv.data.AppBackground
import com.aurral.tv.data.PlayerBackground
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.components.SectionTitle
import com.aurral.tv.ui.components.TextInput
import com.aurral.tv.ui.components.rememberFocus
import com.aurral.tv.ui.opaque

private val presets = listOf(
    "Aurral" to AURRAL_GREEN,
    "Teal" to 0x14B8A6,
    "Sky" to 0x38BDF8,
    "Blue" to 0x3B82F6,
    "Violet" to 0xA78BFA,
    "Pink" to 0xF472B6,
    "Red" to 0xEF4444,
    "Orange" to 0xFB923C,
    "Yellow" to 0xFACC15,
    "White" to 0xFFFFFF,
)

/** What to call the primary color [rgb]: a ready-made one's name, or its code. */
internal fun primaryColorName(rgb: Int?, light: Boolean): String =
    if (light && rgb == 0xFFFFFF) "Black" else presets.firstOrNull { it.second == (rgb ?: AURRAL_GREEN) }?.first ?: colorCode(rgb ?: AURRAL_GREEN)

/** How the app looks. Everything here shows at once, across the whole app. */
@Composable
internal fun AppearancePage() {
    val store = LocalApp.current.store
    val look by store.appearance.collectAsState()
    val current = look.accent ?: AURRAL_GREEN
    val custom = look.custom
    fun useCustom(rgb: Int) = store.updateAppearance { it.copy(accent = rgb, custom = rgb) }

    // The sliders keep their own places: gray has no hue to read back, nor black a strength.
    var picked by remember { mutableStateOf(SliderColor.of(current)) }
    val sliders = if (picked.toRgb() == current) picked else SliderColor.of(current)
    fun slide(to: SliderColor) {
        picked = to
        useCustom(to.toRgb())
    }

    var code by remember(current) { mutableStateOf(colorCode(current)) }
    var problem by remember(current) { mutableStateOf(false) }

    SettingsList {
        item("title") { PageTitle("Appearance") }
        item("mode") {
            SettingChoice(
                "Mode",
                null,
                listOf(false to "Dark", true to "Light"),
                look.light,
                "look:mode",
                primary = true,
            ) { light -> store.updateAppearance { it.copy(light = light) } }
        }
        item("background") {
            SettingChoice(
                "Background",
                "Behind every page. Blurred cover uses the song that's playing, and is plain when nothing is.",
                listOf(
                    AppBackground.PLAIN to "Plain",
                    AppBackground.PURE to if (look.light) "White" else "Black",
                    AppBackground.COLOR to "Primary color",
                    AppBackground.COVER to "Blurred cover",
                ),
                look.background,
                "look:background",
            ) { background -> store.updateAppearance { it.copy(background = background) } }
        }
        item("player-background") {
            SettingChoice(
                "Now Playing background",
                null,
                listOf(
                    PlayerBackground.FADED to "Faded cover",
                    PlayerBackground.COVER to "Blurred cover",
                    PlayerBackground.COLOR to "Primary color",
                    PlayerBackground.PLAIN to "Plain",
                ),
                look.playerBackground,
                "look:player-background",
            ) { background -> store.updateAppearance { it.copy(playerBackground = background) } }
        }
        item("bar") {
            SettingChoice("Now Playing scroll bar", null, listOf(true to "Wavy", false to "Standard"), look.wavyBar, "look:bar") { wavy ->
                store.updateAppearance { it.copy(wavyBar = wavy) }
            }
        }
        item("color-title") { SectionTitle("Primary color") }
        item("presets") {
            // Coming back to the row lands on the color last focused, not on whichever is nearest.
            Row(Modifier.focusRestorer().focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                presets.forEach { (_, rgb) ->
                    Swatch(primaryColorName(rgb, look.light), rgb, selected = rgb == current) {
                        store.updateAppearance { it.copy(accent = rgb.takeIf { rgb != AURRAL_GREEN }) }
                    }
                }
                // The user's own stays to go back to after trying another.
                if (custom != null && presets.none { it.second == custom }) {
                    Swatch("Custom", custom, selected = custom == current) { useCustom(custom) }
                }
            }
        }
        item("custom-title") { SectionTitle("Custom color") }
        item("hue") {
            ColorSlider(
                "Color", "${sliders.hue}°", sliders.hue / 359f, "look:hue",
                (0..6).map { opaque(SliderColor(it * 60 % 360, 100, 100).toRgb()) },
                // Round and round: the ends of this one meet.
            ) { by -> slide(sliders.copy(hue = (sliders.hue + 2 * by).mod(360))) }
        }
        item("strength") {
            ColorSlider(
                "Strength", "${sliders.strength}%", sliders.strength / 100f, "look:strength",
                listOf(0, 100).map { opaque(sliders.copy(strength = it).toRgb()) },
            ) { by -> slide(sliders.copy(strength = (sliders.strength + by).coerceIn(0, 100))) }
        }
        item("brightness") {
            ColorSlider(
                "Brightness", "${sliders.brightness}%", sliders.brightness / 100f, "look:brightness",
                listOf(0, 100).map { opaque(sliders.copy(brightness = it).toRgb()) },
            ) { by -> slide(sliders.copy(brightness = (sliders.brightness + by).coerceIn(0, 100))) }
        }
        item("code") {
            TextInput(
                code,
                { code = it; problem = false },
                "Color code, like #1E90FF",
                Modifier.fillMaxWidth(),
                onSubmit = {
                    val rgb = parseColorCode(code)
                    if (rgb == null) problem = true else useCustom(rgb)
                },
            )
        }
        if (problem) item("problem") { SettingsNote("That isn't a color code. It's # and six digits or letters from A to F, like #1E90FF.", warning = true) }
        item("note") {
            SettingsNote(
                "Left and Right move a slider; hold to go faster. Or type a color code. " +
                    (if (look.light) "Colors too pale for light mode show darker, so " else "Very dark colors show a little lighter, so ") +
                    "you can always see what's highlighted.",
            )
        }
    }
}

/** A ready-made color to choose. Its ring is the text's color, as one in the color itself wouldn't show. */
@Composable
private fun Swatch(name: String, rgb: Int, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val accent = accentOf(rgb, AurralColors.light)
    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            modifier = Modifier.size(54.dp).onFocusChanged { focused = it.isFocused }.rememberFocus("look:swatch:$rgb"),
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) {
            Box(
                Modifier
                    .size(54.dp)
                    .then(if (focused) Modifier.border(BorderStroke(3.dp, AurralColors.Text), CircleShape) else Modifier)
                    .padding(6.dp)
                    .background(opaque(accent.main), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(Icons.Check, "In use", tint = opaque(accent.on), modifier = Modifier.size(22.dp))
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.bodySmall,
            color = if (focused || selected) AurralColors.Text else AurralColors.Subtle,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** A bar of [colors] with a marker at [at]. Left and Right call [onMove] with how many steps to go: more at a time when held. */
@Composable
private fun ColorSlider(title: String, value: String, at: Float, focusKey: String, colors: List<Color>, onMove: (Int) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .rememberFocus(focusKey)
            .onKeyEvent { event ->
                val way = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) onMove(if (event.nativeKeyEvent.repeatCount > 0) way * 3 else way)
                true
            }
            .focusable()
            .background(if (focused) AurralColors.SurfaceHigh else AurralColors.Surface, shape)
            .then(if (focused) Modifier.border(BorderStroke(2.dp, AurralColors.Brand), shape) else Modifier)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(120.dp))
        Canvas(Modifier.weight(1f).height(24.dp)) {
            val bar = 12.dp.toPx()
            drawRoundRect(
                Brush.horizontalGradient(colors),
                topLeft = Offset(0f, (size.height - bar) / 2),
                size = size.copy(height = bar),
                cornerRadius = CornerRadius(bar / 2),
            )
            // White inside black, to show on any color.
            val radius = size.height / 2
            val center = Offset(radius + (size.width - 2 * radius) * at.coerceIn(0f, 1f), radius)
            drawCircle(Color.Black, radius, center)
            drawCircle(Color.White, radius - 2.dp.toPx(), center)
        }
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = AurralColors.Subtle,
            textAlign = TextAlign.End,
            modifier = Modifier.width(64.dp),
        )
    }
}
