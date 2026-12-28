package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

enum class SpeechPriority {
    CRITICAL_HAZARD,
    USER_QUERY,
    SIGN_TEXT,
    ROUTINE_SCENE
}

/**
 * Accessible Text-to-Speech feedback controller with priority queueing, duplicate suppression,
 * interruptible speech, Bluetooth earphone routing via USAGE_ASSISTANCE_ACCESSIBILITY, and hazard haptics.
 */
class AudioFeedbackManager(private val context: Context) : TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "AudioFeedbackManager"
        private const val DEDUP_COOLDOWN_MS = 18_000L
    }

    private var tts: TextToSpeech? = null
    private var isReady = false
    private var lastSpokenText = ""
    private var lastSpokenAtMs = 0L
    private var speechRate = 1.0f

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _engineStatus = MutableStateFlow("Initializing speech engine…")
    val engineStatus: StateFlow<String> = _engineStatus.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val result = engine.setLanguage(Locale.getDefault())
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.language = Locale.US
            }
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.setSpeechRate(speechRate)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                }
            })
            isReady = true
            _engineStatus.value = "TTS Ready"
        } else {
            _engineStatus.value = "TTS unavailable"
            Log.e(TAG, "TTS init failed with status $status")
        }
    }

    fun setSpeechRate(rate: Float) {
        speechRate = rate.coerceIn(0.6f, 1.8f)
        tts?.setSpeechRate(speechRate)
    }

    /**
     * Speaks a response if it passes deduplication rules.
     * Returns true if queued/spoken, false if suppressed as duplicate.
     */
    fun speak(
        text: String,
        priority: SpeechPriority = SpeechPriority.ROUTINE_SCENE,
        hapticOnHazard: Boolean = true,
        forceSpeak: Boolean = false
    ): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false

        val now = System.currentTimeMillis()
        if (!forceSpeak && priority == SpeechPriority.ROUTINE_SCENE) {
            val normalized = cleaned.lowercase()
            if (normalized == lastSpokenText && (now - lastSpokenAtMs) < DEDUP_COOLDOWN_MS) {
                Log.d(TAG, "Suppressed duplicate announcement.")
                return false
            }
        }

        if (priority == SpeechPriority.CRITICAL_HAZARD && hapticOnHazard) {
            triggerHazardVibration()
        }

        val engine = tts
        if (!isReady || engine == null) return false

        val queueMode = when (priority) {
            SpeechPriority.CRITICAL_HAZARD,
            SpeechPriority.USER_QUERY -> TextToSpeech.QUEUE_FLUSH
            SpeechPriority.SIGN_TEXT,
            SpeechPriority.ROUTINE_SCENE -> if (_isSpeaking.value) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH
        }

        val utteranceId = UUID.randomUUID().toString()
        engine.speak(cleaned, queueMode, null, utteranceId)
        lastSpokenText = cleaned.lowercase()
        lastSpokenAtMs = now
        return true
    }

    fun stopSpeaking() {
        tts?.stop()
        _isSpeaking.value = false
    }

    private fun triggerHazardVibration() {
        try {
            val pattern = longArrayOf(0, 120, 80, 180)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, -1)
                }
            }
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
