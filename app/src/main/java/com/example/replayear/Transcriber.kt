package com.example.replayear

import android.os.Build
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

sealed class TranscribeResult {
    data class Success(val text: String) : TranscribeResult()
    data class Failure(val message: String) : TranscribeResult()
}

/**
 * On-device speech-to-text for saved clips, using Google's ML Kit GenAI Speech Recognition
 * (alpha). The audio is processed on the phone. The language model is downloaded once by
 * Google Play services.
 *
 * Everything that touches the ML Kit API lives in this one file, so if the alpha API changes
 * only this file needs fixing.
 */
object Transcriber {
    /** "Basic" mode needs Android 12 (API 31) or newer. */
    private const val MIN_SDK = 31

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= MIN_SDK

    /** The transcript is stored next to the clip: clip_X.wav -> clip_X.txt */
    fun transcriptFile(clip: File): File =
        File(clip.parentFile, clip.nameWithoutExtension + ".txt")

    suspend fun transcribe(
        clip: File,
        locale: Locale,
        onStatus: (String) -> Unit
    ): TranscribeResult = withContext(Dispatchers.IO) {
        if (!isSupported()) {
            return@withContext TranscribeResult.Failure("Transcription needs Android 12 or newer")
        }

        val options = speechRecognizerOptions {
            this.locale = locale
            preferredMode = SpeechRecognizerOptions.Mode.MODE_BASIC
        }
        val recognizer = SpeechRecognition.getClient(options)
        var source: AudioSource? = null

        try {
            val status = recognizer.checkStatus()
            if (status == FeatureStatus.UNAVAILABLE) {
                return@withContext TranscribeResult.Failure(
                    "This language is not available on this phone"
                )
            }
            if (status == FeatureStatus.DOWNLOADABLE || status == FeatureStatus.DOWNLOADING) {
                onStatus("Downloading language model...")
                var downloadFailed = false
                recognizer.download().collect { s ->
                    if (s is DownloadStatus.DownloadFailed) downloadFailed = true
                }
                if (downloadFailed) {
                    return@withContext TranscribeResult.Failure(
                        "Could not download the language model. Check your connection and try again."
                    )
                }
            }

            onStatus("Transcribing...")
            val audio = AudioSource.fromFile(clip)
            source = audio
            val request = speechRecognizerRequest { audioSource = audio }

            val text = StringBuilder()
            var sawError = false
            recognizer.startRecognition(request).collect { response ->
                when (response) {
                    is SpeechRecognizerResponse.FinalTextResponse -> {
                        val piece = response.text.trim()
                        if (piece.isNotEmpty()) {
                            if (text.isNotEmpty()) text.append(' ')
                            text.append(piece)
                        }
                    }
                    is SpeechRecognizerResponse.ErrorResponse -> sawError = true
                    else -> Unit
                }
            }

            val result = text.toString()
            when {
                result.isNotBlank() -> {
                    transcriptFile(clip).writeText(result)
                    TranscribeResult.Success(result)
                }
                sawError -> TranscribeResult.Failure("Transcription failed. Try again.")
                else -> TranscribeResult.Failure("No speech was recognized in this clip")
            }
        } catch (e: Exception) {
            TranscribeResult.Failure(e.message ?: "Transcription failed")
        } finally {
            try { source?.close() } catch (_: Exception) {}
            try { recognizer.close() } catch (_: Exception) {}
        }
    }
}
