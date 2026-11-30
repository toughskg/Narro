package com.blueskk.narro.app.playback.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class VoiceOption(val name: String, val localeTag: String, val requiresNetwork: Boolean)

data class VoiceCatalogState(
    val voices: List<VoiceOption> = emptyList(),
    val loading: Boolean = false,
    val unavailable: Boolean = false,
)

/** Owns a short-lived engine; it is always released, including cancellation and init errors. */
suspend fun loadSystemVoices(context: Context): List<VoiceOption> = withContext(Dispatchers.Main.immediate) {
    val handler = Handler(Looper.getMainLooper())
    var engine: TextToSpeech? = null
    try {
        suspendCancellableCoroutine { continuation ->
            engine = TextToSpeech(context.applicationContext) { status ->
                handler.post {
                    if (!continuation.isActive) return@post
                    try {
                        check(status == TextToSpeech.SUCCESS)
                        val voices = engine?.voices.orEmpty()
                            .filterNot { it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                            .map { VoiceOption(it.name, it.locale.toLanguageTag(), it.isNetworkConnectionRequired) }
                            .sortedWith(compareBy(VoiceOption::localeTag, VoiceOption::name))
                        continuation.resume(voices)
                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                    }
                }
            }
            continuation.invokeOnCancellation { handler.post { engine?.shutdown() } }
        }
    } finally {
        engine?.shutdown()
    }
}
