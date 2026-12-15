package com.wavy.music.ui.component

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.wavy.music.R
import com.wavy.music.constants.AppLanguageKey
import com.wavy.music.constants.ContentLanguageKey
import com.wavy.music.constants.SYSTEM_DEFAULT
import com.wavy.music.utils.rememberPreference
import kotlinx.coroutines.delay
import java.util.Locale

/** The recogniser ends on its own on silence; this only covers a recogniser that never does. */
private const val LISTEN_TIMEOUT_MS = 15_000L

/**
 * Microphone action that dictates a search query.
 *
 * Runs the device recogniser in-process, so the app shows its own listening state and no other
 * product's prompt appears. The control is not drawn at all when the device has no recogniser, or
 * after the microphone permission was refused, instead of showing a button that cannot work.
 */
@Composable
fun VoiceSearchAction(
    onPartialText: (String) -> Unit,
    onResult: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appLanguage by rememberPreference(AppLanguageKey, SYSTEM_DEFAULT)
    val contentLanguage by rememberPreference(ContentLanguageKey, SYSTEM_DEFAULT)
    val languageTag =
        remember(appLanguage, contentLanguage) {
            listOf(appLanguage, contentLanguage)
                .firstOrNull { it != SYSTEM_DEFAULT && it.isNotBlank() }
                ?: Locale.getDefault().toLanguageTag()
        }

    val available =
        remember(context) {
            runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
        }
    var permissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRefused by rememberSaveable { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }

    val currentPartialText = rememberUpdatedState(onPartialText)
    val currentResult = rememberUpdatedState(onResult)

    val listener =
        remember {
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) = Unit

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    listening = false
                }

                override fun onError(error: Int) {
                    listening = false
                }

                override fun onEvent(
                    eventType: Int,
                    params: Bundle?,
                ) = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults.firstResult()?.let { currentPartialText.value(it) }
                }

                override fun onResults(results: Bundle?) {
                    listening = false
                    results.firstResult()?.let { currentResult.value(it) }
                }
            }
        }

    DisposableEffect(context, available) {
        if (available) {
            recognizer = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
            recognizer?.setRecognitionListener(listener)
        }
        onDispose {
            recognizer?.destroy()
            recognizer = null
        }
    }

    val startListening = {
        recognizer?.let { speechRecognizer ->
            val intent =
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
            listening = true
            runCatching { speechRecognizer.startListening(intent) }
                .onFailure { listening = false }
        }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permissionGranted = granted
            if (granted) {
                startListening()
            } else {
                permissionRefused = true
            }
        }

    LaunchedEffect(listening) {
        if (listening) {
            delay(LISTEN_TIMEOUT_MS)
            recognizer?.stopListening()
        }
    }

    if (!available || permissionRefused) return

    IconButton(
        onClick = {
            when {
                !permissionGranted -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                listening -> recognizer?.stopListening()
                else -> startListening()
            }
        },
        modifier = modifier,
    ) {
        Icon(
            painter = painterResource(R.drawable.mic),
            contentDescription = stringResource(R.string.search_by_voice),
            tint = if (listening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun Bundle?.firstResult(): String? =
    this
        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        ?.firstOrNull()
        ?.takeIf { it.isNotBlank() }
