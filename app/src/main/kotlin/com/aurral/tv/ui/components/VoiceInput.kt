package com.aurral.tv.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.aurral.tv.aurralApp

private const val NEEDS_MICROPHONE = "Voice search needs the microphone. You can allow it in the TV's settings for Aurral TV."

/** Listening for a spoken search, with what's been heard so far. */
@Stable
class VoiceInput internal constructor(
    private val context: Context,
    private val onHeard: (String) -> Unit,
) : RecognitionListener {
    var listening by mutableStateOf(false)
        private set

    /** The words heard so far while [listening]. */
    var heard by mutableStateOf("")
        private set

    private val recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { it.setRecognitionListener(this) }
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    /** Holds the sound while listening; nothing here plays, so losing it means nothing. */
    private val hold = AudioManager.OnAudioFocusChangeListener { }

    /** Set once asked to stop, until what was heard so far comes back. */
    private var stopping = false

    /** Starts listening; if it already is, stops and takes what was said so far. A press after that gives up on it. */
    internal fun press() {
        when {
            !listening -> listen()
            !stopping -> {
                stopping = true
                recognizer.stopListening()
            }
            else -> {
                recognizer.cancel()
                finish()
            }
        }
    }

    // The newer way to ask for the sound isn't on the oldest TVs this runs on.
    @Suppress("DEPRECATION")
    private fun listen() {
        heard = ""
        stopping = false
        listening = true
        // Whatever is playing waits, here or in another app, so the microphone hears only the listener.
        audio.requestAudioFocus(hold, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        try {
            recognizer.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName),
            )
        } catch (e: RuntimeException) {
            finish()
            toast("This TV's voice input didn't start.")
        }
    }

    /** Done listening: the music goes on. */
    @Suppress("DEPRECATION")
    private fun finish() {
        listening = false
        stopping = false
        heard = ""
        audio.abandonAudioFocus(hold)
    }

    internal fun release() {
        finish()
        recognizer.destroy()
    }

    private fun toast(text: String) = context.aurralApp.toaster.show(text)

    private fun Bundle?.words(): String? = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    override fun onPartialResults(partialResults: Bundle?) {
        if (listening) partialResults.words()?.let { heard = it }
    }

    override fun onResults(results: Bundle?) {
        finish()
        results.words()?.trim()?.takeIf { it.isNotEmpty() }?.let(onHeard)
    }

    override fun onError(error: Int) {
        finish()
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> toast("Didn't catch that. Press the mic and try again.")
            SpeechRecognizer.ERROR_CLIENT -> Unit // Called off.
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> toast(NEEDS_MICROPHONE)
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                toast("Voice search couldn't reach the speech service. Try again in a moment.")
            else -> toast("Voice search didn't work. Try again.")
        }
    }

    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}

/** A [VoiceInput] and what its button does: the first press asks for the microphone. */
@Stable
class VoiceButton internal constructor(private val input: VoiceInput, private val onPress: () -> Unit) {
    val listening get() = input.listening
    val heard get() = input.heard
    fun press() = onPress()
}

/**
 * Listens inside the app, with the TV's speech recognizer, and hands [onHeard]
 * what was said. The TV's own voice screen isn't used: on a SHIELD it opened
 * but never listened. Null on a TV that can't recognize speech.
 */
@Composable
fun rememberVoiceInput(onHeard: (String) -> Unit): VoiceButton? {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onHeard)
    val input = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) VoiceInput(context) { latest(it) } else null
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) input?.press() else context.aurralApp.toaster.show(NEEDS_MICROPHONE)
    }
    DisposableEffect(input) { onDispose { input?.release() } }
    return remember(input) {
        input?.let {
            VoiceButton(it) {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) it.press()
                else ask.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}
