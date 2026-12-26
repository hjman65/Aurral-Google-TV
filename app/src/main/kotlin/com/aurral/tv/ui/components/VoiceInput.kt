package com.aurral.tv.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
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

/** Listening for a spoken search, with what's been heard so far. */
@Stable
class VoiceInput internal constructor(private val toggle: () -> Unit) {
    var listening by mutableStateOf(false)
        internal set

    /** The words heard so far while [listening]. */
    var heard by mutableStateOf("")
        internal set

    /** Starts listening, or stops if it already is. */
    fun press() = toggle()
}

/**
 * Listens inside the app, with the TV's speech recognizer, and hands [onHeard]
 * what was said. The TV's own voice screen can't be used: on Google TV it opens
 * but never hears an app that sends people to it. The first press asks for the
 * microphone. Null on a TV that can't recognize speech.
 */
@Composable
fun rememberVoiceInput(onHeard: (String) -> Unit): VoiceInput? {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onHeard)
    val available = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    val recognizer = remember { if (available) SpeechRecognizer.createSpeechRecognizer(context) else null }
    var voice: VoiceInput? = null

    fun listen() {
        val r = recognizer ?: return
        val v = voice ?: return
        v.heard = ""
        v.listening = true
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { v.heard = it }
            }

            override fun onResults(results: Bundle?) {
                v.listening = false
                val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                v.heard = ""
                if (!said.isNullOrEmpty()) latest(said)
            }

            override fun onError(error: Int) {
                v.listening = false
                v.heard = ""
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        context.aurralApp.toaster.show("Didn't catch that. Press the mic and try again.")
                    SpeechRecognizer.ERROR_CLIENT -> Unit // Stopped by a second press.
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        context.aurralApp.toaster.show("Voice search needs the microphone. You can allow it in the TV's settings for Aurral TV.")
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                        context.aurralApp.toaster.show("Voice search couldn't reach Google. Try again in a moment.")
                    else -> context.aurralApp.toaster.show("Voice search didn't work. Try again.")
                }
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        try {
            r.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName),
            )
        } catch (e: RuntimeException) {
            v.listening = false
            context.aurralApp.toaster.show("This TV's voice input didn't start.")
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else context.aurralApp.toaster.show("Voice search needs the microphone. You can allow it in the TV's settings for Aurral TV.")
    }
    voice = remember {
        VoiceInput {
            val v = voice
            when {
                v?.listening == true -> recognizer?.stopListening()
                context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> listen()
                else -> ask.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
    DisposableEffect(recognizer) { onDispose { recognizer?.destroy() } }
    return voice.takeIf { available }
}
