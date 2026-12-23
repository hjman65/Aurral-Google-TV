package com.aurral.tv.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.Track
import org.json.JSONObject

/** Where a fix is made. */
enum class SoundFix { App, Device }

/** Whether a song reaches the TV as good as its file, as far as the app can tell, and what to do if not. */
data class SoundCheck(
    val reduced: Boolean,
    val title: String,
    val details: List<Pair<String, String>>,
    val fixes: Set<SoundFix>,
)

/** What the device does with sound after the app hands it over. */
enum class SoundPath {
    /** A Shield whose Dolby audio processing re-encodes everything. */
    ShieldDolby,
    /** A Shield with Dolby audio processing off. */
    ShieldPlain,
    Bluetooth,
    /** Android doesn't say, so neither does the app. */
    Unknown,
}

/**
 * The Shield describes its sound to Netflix in this setting, which any app can
 * read. Atmos "mixing" is on there only while Dolby audio processing is.
 */
const val SHIELD_SOUND_SETTING = "nrdp_audio_platform_capabilities"

fun soundPath(context: Context): SoundPath {
    val outputs = context.getSystemService(AudioManager::class.java)
        ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.map { it.type }.orEmpty()
    if (AudioDeviceInfo.TYPE_BLUETOOTH_A2DP in outputs) return SoundPath.Bluetooth
    // The Shield has separate settings for USB, which this one says nothing of.
    val usb = AudioDeviceInfo.TYPE_USB_DEVICE in outputs || AudioDeviceInfo.TYPE_USB_HEADSET in outputs
    if (usb || !Build.MANUFACTURER.equals("NVIDIA", ignoreCase = true)) return SoundPath.Unknown
    return shieldPath(runCatching { Settings.Global.getString(context.contentResolver, SHIELD_SOUND_SETTING) }.getOrNull())
}

internal fun shieldPath(setting: String?): SoundPath {
    val mixing = runCatching { JSONObject(setting!!).getJSONObject("audiocaps").getJSONObject("atmos").getBoolean("mixing") }.getOrNull()
    return when (mixing) {
        true -> SoundPath.ShieldDolby
        false -> SoundPath.ShieldPlain
        null -> SoundPath.Unknown
    }
}

/** Null for a preview, which is never the whole file. */
fun soundCheck(app: AurralTvApp, track: Track, flacCopy: Boolean, path: SoundPath): SoundCheck? {
    if (track.streamPath == null) return null
    val options = MediaItems.options(app)
    val settings = app.store.settings.value
    return soundCheck(
        song = MediaItems.qualityLabel(track, options, flacCopy),
        transcoded = MediaItems.transcodes(track, options, flacCopy),
        flacCopy = MediaItems.usesFlacCopy(track, options, flacCopy),
        levelled = settings.levelLoudTracks || settings.turnUpQuietTracks,
        path = path,
    )
}

internal fun soundCheck(song: String?, transcoded: Boolean, flacCopy: Boolean, levelled: Boolean, path: SoundPath): SoundCheck {
    val details = mutableListOf<Pair<String, String>>()
    val fixes = linkedSetOf<SoundFix>()
    var reduced = false
    if (transcoded) details += "Stream format" to "Aurral converts this song to ${song ?: "a smaller format"}, which loses detail."
    if (levelled) details += "Volume levelling" to "Some songs are changed to even out their volume."
    if (transcoded || levelled) {
        reduced = true
        fixes += SoundFix.App
        val steps = listOfNotNull(
            "set Stream format to Original, for songs queued after that".takeIf { transcoded },
            "turn off both Volume options".takeIf { levelled },
        )
        details += "To fix" to "In Playback settings, ${steps.joinToString(", and ")}."
    }
    when (path) {
        SoundPath.ShieldDolby -> {
            reduced = true
            fixes += SoundFix.Device
            details += "Your Shield" to "Dolby audio processing is on, so music is converted to 48 kHz, 16-bit and may be compressed."
            details += "To fix" to "In the Shield's settings: Device Preferences, Display & Sound, Advanced sound settings, then turn on Match content audio resolution."
            details += "But first" to "That turns Dolby audio processing off for every app. Netflix loses Atmos, and other apps may sound different."
        }
        SoundPath.ShieldPlain ->
            details += "Your Shield" to "Dolby audio processing is off, which is best for music. Aurral TV can't see whether Match content audio resolution is on; it should be, in Advanced sound settings."
        SoundPath.Bluetooth -> {
            reduced = true
            details += "Bluetooth" to "A Bluetooth speaker or headphones is connected, and Bluetooth compresses sound."
            details += "To fix" to "Use HDMI or another wired connection."
        }
        SoundPath.Unknown ->
            details += "Your TV" to "It may still convert the sound, and Aurral TV can't see that. Look in its sound settings for an option to match or pass through the original audio."
    }
    val title = when {
        reduced -> "Not at full quality"
        flacCopy -> "Converted to FLAC so your TV can play it"
        else -> "Sent exactly as the file is"
    }
    return SoundCheck(reduced, title, details, fixes)
}
