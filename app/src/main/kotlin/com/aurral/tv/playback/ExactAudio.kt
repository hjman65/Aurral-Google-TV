package com.aurral.tv.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaFormat
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.util.ArrayList

/**
 * Plays each file at its own bit depth. Left alone, Android decodes a 24-bit
 * FLAC to 16 bits and the rest is lost. Deeper files are decoded to 32-bit
 * float instead, which holds every 24-bit sample exactly; 16-bit files stay
 * 16-bit. The sample rate is always the file's own.
 */
@OptIn(UnstableApi::class)
class ExactRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    init {
        setEnableAudioFloatOutput(true)
    }

    /**
     * Keeps about a second of sound queued for Android instead of a quarter to
     * three quarters, so the music has more to go on when the TV gets busy.
     * It didn't stop the crackling heard now and then on a SHIELD, whose HDMI
     * output runs dry further on; what sets that off isn't known. Pausing, seeking and the volume still act at once: they don't
     * wait for the queue to play out.
     */
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioTrackBufferSizeProvider(
                DefaultAudioTrackBufferSizeProvider.Builder()
                    .setMinPcmBufferDurationUs(750_000)
                    .setTargetPcmBufferDurationUs(1_000_000)
                    .setMaxPcmBufferDurationUs(1_500_000)
                    .build(),
            )
            .build()

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        out.add(ExactAudioRenderer(context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink))
    }
}

@OptIn(UnstableApi::class)
private class ExactAudioRenderer(
    context: Context,
    adapters: MediaCodecAdapter.Factory,
    selector: MediaCodecSelector,
    fallback: Boolean,
    handler: Handler,
    listener: AudioRendererEventListener,
    sink: AudioSink,
) : MediaCodecAudioRenderer(context, adapters, selector, fallback, handler, listener, sink) {

    override fun getMediaFormat(format: Format, codecMimeType: String, codecMaxInputSize: Int, codecOperatingRate: Float): MediaFormat =
        super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate).apply {
            if (!needsFloat(format)) setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        }

    /** A decoder keeps the depth it was started with, so a song of another depth gets a new one. */
    override fun canReuseCodec(codecInfo: MediaCodecInfo, oldFormat: Format, newFormat: Format, isAdaptiveFormatChange: Boolean): DecoderReuseEvaluation {
        val evaluation = super.canReuseCodec(codecInfo, oldFormat, newFormat, isAdaptiveFormatChange)
        if (needsFloat(oldFormat) == needsFloat(newFormat) || evaluation.result == DecoderReuseEvaluation.REUSE_RESULT_NO) return evaluation
        return DecoderReuseEvaluation(
            codecInfo.name, oldFormat, newFormat, DecoderReuseEvaluation.REUSE_RESULT_NO,
            DecoderReuseEvaluation.DISCARD_REASON_AUDIO_ENCODING_CHANGED,
        )
    }
}

/** Whether 16 bits can't hold this file's samples. A lossless file that doesn't say is taken to need more. */
@OptIn(UnstableApi::class)
internal fun needsFloat(format: Format): Boolean = when (format.pcmEncoding) {
    Format.NO_VALUE, C.ENCODING_INVALID -> format.sampleMimeType == MimeTypes.AUDIO_FLAC || format.sampleMimeType == MimeTypes.AUDIO_ALAC
    else -> Util.isEncodingHighResolutionPcm(format.pcmEncoding)
}

/** What the player hands to Android, in words. */
@OptIn(UnstableApi::class)
internal fun outputLabel(config: AudioSink.AudioTrackConfig): String {
    val depth = when (config.encoding) {
        C.ENCODING_PCM_16BIT -> "16-bit"
        C.ENCODING_PCM_FLOAT -> "32-bit float (keeps all 24 bits)"
        C.ENCODING_PCM_24BIT -> "24-bit"
        C.ENCODING_PCM_32BIT -> "32-bit"
        else -> null
    }
    val khz = config.sampleRate / 1000.0
    return listOfNotNull(depth, (if (khz % 1.0 == 0.0) "${khz.toInt()}" else "$khz") + " kHz").joinToString(" · ")
}
