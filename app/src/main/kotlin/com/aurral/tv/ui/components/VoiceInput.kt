package com.aurral.tv.ui.components

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.aurral.tv.aurralApp

/**
 * Opens the TV's own voice input screen and hands [onHeard] what was said.
 * That screen does the listening, so the app needs no microphone permission.
 * Null on a TV that has none.
 */
@Composable
fun rememberVoiceInput(prompt: String, onHeard: (String) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onHeard)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (result.resultCode == Activity.RESULT_OK && !said.isNullOrEmpty()) latest(said)
    }
    val intent = remember(prompt) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    }
    val available = remember(intent) { intent.resolveActivity(context.packageManager) != null }
    if (!available) return null
    return {
        try {
            launcher.launch(intent)
        } catch (e: RuntimeException) {
            // Missing after all, or closed to other apps.
            context.aurralApp.toaster.show("This TV's voice input didn't open.")
        }
    }
}
