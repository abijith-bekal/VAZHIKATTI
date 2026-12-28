package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PiSightApplication
import com.example.ai.AiCallResult
import com.example.audio.SpeechPriority
import com.example.data.MonitorSettings
import com.example.data.MonitoringMode
import com.example.streaming.FrameAnalyzer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MonitorEntry(
    val id: Long = System.nanoTime(),
    val timestampMs: Long = System.currentTimeMillis(),
    val modeLabel: String,
    val question: String = "",
    val response: String,
    val urgency: String = "NORMAL",
    val detectedText: String = "",
    val isError: Boolean = false
)

sealed interface LiveAiStatus {
    data object Idle : LiveAiStatus
    data object Analyzing : LiveAiStatus
    data class Streaming(val text: String) : LiveAiStatus
    data class Ready(val text: String, val urgency: String = "NORMAL", val detectedText: String = "") : LiveAiStatus
    data class Skipped(val deltaPercent: Float) : LiveAiStatus
    data class Error(val message: String) : LiveAiStatus
}

class LiveMonitorViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as PiSightApplication).container

    val settings: StateFlow<MonitorSettings> = container.preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MonitorSettings())

    val isSpeaking: StateFlow<Boolean> = container.audioFeedback.isSpeaking

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _aiStatus = MutableStateFlow<LiveAiStatus>(LiveAiStatus.Idle)
    val aiStatus: StateFlow<LiveAiStatus> = _aiStatus.asStateFlow()

    private val _history = MutableStateFlow<List<MonitorEntry>>(emptyList())
    val history: StateFlow<List<MonitorEntry>> = _history.asStateFlow()

    private val _framesSent = MutableStateFlow(0)
    val framesSent: StateFlow<Int> = _framesSent.asStateFlow()

    private var monitorLoopJob: Job? = null
    private var frameProvider: (() -> Bitmap?)? = null
    private var isRequestInFlight = false

    init {
        viewModelScope.launch {
            val initial = container.preferences.settingsFlow.first()
            container.audioFeedback.setSpeechRate(initial.speechRate)
        }
    }

    fun attachFrameProvider(provider: () -> Bitmap?) {
        frameProvider = provider
    }

    fun toggleMonitoring() {
        if (_isMonitoring.value) {
            stopMonitoring()
        } else {
            startMonitoring()
        }
    }

    fun startMonitoring() {
        if (_isMonitoring.value) return
        _isMonitoring.value = true
        FrameAnalyzer.reset()
        container.audioFeedback.speak(
            "Live monitoring started.",
            priority = SpeechPriority.USER_QUERY,
            forceSpeak = true
        )

        monitorLoopJob = viewModelScope.launch {
            // Brief settle delay so PreviewView renders its first frame cleanly
            delay(800L)
            while (isActive && _isMonitoring.value) {
                val current = settings.value
                analyzeFrameInternal(forceSpeak = false, isManual = false)
                delay(current.intervalSeconds * 1000L)
            }
        }
    }

    fun stopMonitoring() {
        _isMonitoring.value = false
        monitorLoopJob?.cancel()
        monitorLoopJob = null
        container.audioFeedback.stopSpeaking()
        if (_aiStatus.value is LiveAiStatus.Analyzing || _aiStatus.value is LiveAiStatus.Skipped) {
            _aiStatus.value = LiveAiStatus.Idle
        }
    }

    fun describeNow() {
        viewModelScope.launch {
            analyzeFrameInternal(forceSpeak = true, isManual = true)
        }
    }

    fun askQuestionWithCamera(question: String) {
        val cleaned = question.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            val rawFrame = frameProvider?.invoke()
            val frame = rawFrame?.let { FrameAnalyzer.downscaleForGemini(it) }
            val currentSettings = settings.value

            _aiStatus.value = LiveAiStatus.Analyzing
            isRequestInFlight = true
            try {
                when (val result = container.geminiRepository.askAssistant(
                    question = cleaned,
                    mode = currentSettings.mode,
                    latestFrame = frame,
                    onStreamingDelta = { partial ->
                        _aiStatus.value = LiveAiStatus.Streaming(partial)
                    }
                )) {
                    is AiCallResult.Success -> {
                        val answer = result.data
                        _aiStatus.value = LiveAiStatus.Ready(answer, urgency = "NORMAL")
                        _framesSent.update { it + if (frame != null) 1 else 0 }
                        recordEntry(
                            MonitorEntry(
                                modeLabel = currentSettings.mode.shortLabel,
                                question = cleaned,
                                response = answer,
                                urgency = "NORMAL"
                            )
                        )
                        if (currentSettings.autoSpeak) {
                            container.audioFeedback.speak(
                                answer,
                                priority = SpeechPriority.USER_QUERY,
                                forceSpeak = true
                            )
                        }
                    }
                    is AiCallResult.Error -> {
                        _aiStatus.value = LiveAiStatus.Error(result.message)
                        recordEntry(
                            MonitorEntry(
                                modeLabel = currentSettings.mode.shortLabel,
                                question = cleaned,
                                response = result.message,
                                urgency = "HIGH",
                                isError = true
                            )
                        )
                        if (currentSettings.autoSpeak) {
                            container.audioFeedback.speak(
                                result.message,
                                priority = SpeechPriority.USER_QUERY,
                                forceSpeak = true
                            )
                        }
                    }
                }
            } finally {
                isRequestInFlight = false
            }
        }
    }

    private suspend fun analyzeFrameInternal(forceSpeak: Boolean, isManual: Boolean) {
        if (isRequestInFlight && !isManual) return
        val rawBitmap = frameProvider?.invoke() ?: run {
            if (isManual) {
                _aiStatus.value = LiveAiStatus.Error("Camera preview is not ready yet. Try again in a moment.")
            }
            return
        }

        val currentSettings = settings.value
        val frame = FrameAnalyzer.downscaleForGemini(rawBitmap)

        val delta = FrameAnalyzer.computeSceneChangePercent(frame, commitAsReference = false)
        val threshold = 2.6f
        if (!forceSpeak && currentSettings.skipUnchangedScenes && delta < threshold) {
            _aiStatus.value = LiveAiStatus.Skipped(delta)
            return
        }

        FrameAnalyzer.computeSceneChangePercent(frame, commitAsReference = true)
        _aiStatus.value = LiveAiStatus.Analyzing
        isRequestInFlight = true
        try {
            when (val result = container.geminiRepository.analyzeFrame(frame, currentSettings.mode, forceSpeak)) {
                is AiCallResult.Success -> {
                    val data = result.data
                    val spoken = if (data.detectedText.isNotBlank() &&
                        !data.summary.contains(data.detectedText, ignoreCase = true)
                    ) {
                        "${data.summary} Text reads: ${data.detectedText}"
                    } else {
                        data.summary
                    }
                    _framesSent.update { it + 1 }
                    _aiStatus.value = LiveAiStatus.Ready(
                        text = data.summary,
                        urgency = data.urgency,
                        detectedText = data.detectedText
                    )
                    recordEntry(
                        MonitorEntry(
                            modeLabel = currentSettings.mode.shortLabel,
                            response = data.summary,
                            urgency = data.urgency,
                            detectedText = data.detectedText
                        )
                    )
                    if (currentSettings.autoSpeak && data.shouldSpeak) {
                        val priority = when (data.urgency) {
                            "CRITICAL" -> SpeechPriority.CRITICAL_HAZARD
                            "HIGH" -> SpeechPriority.SIGN_TEXT
                            else -> SpeechPriority.ROUTINE_SCENE
                        }
                        container.audioFeedback.speak(
                            text = spoken,
                            priority = priority,
                            hapticOnHazard = currentSettings.hapticOnHazard,
                            forceSpeak = forceSpeak
                        )
                    }
                }
                is AiCallResult.Error -> {
                    _aiStatus.value = LiveAiStatus.Error(result.message)
                    if (isManual) {
                        container.audioFeedback.speak(
                            result.message,
                            priority = SpeechPriority.USER_QUERY,
                            forceSpeak = true
                        )
                    }
                }
            }
        } finally {
            isRequestInFlight = false
        }
    }

    private fun recordEntry(entry: MonitorEntry) {
        _history.update { (listOf(entry) + it).take(50) }
    }

    fun selectMode(mode: MonitoringMode) {
        viewModelScope.launch {
            container.preferences.setMode(mode)
            FrameAnalyzer.reset()
            container.audioFeedback.speak(
                "${mode.shortLabel} mode.",
                priority = SpeechPriority.USER_QUERY,
                forceSpeak = true
            )
        }
    }

    fun toggleCameraFacing() {
        viewModelScope.launch {
            container.preferences.setUseBackCamera(!settings.value.useBackCamera)
            FrameAnalyzer.reset()
        }
    }

    fun setIntervalSeconds(seconds: Int) {
        viewModelScope.launch { container.preferences.setIntervalSeconds(seconds) }
    }

    fun setAutoSpeak(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setAutoSpeak(enabled) }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch {
            container.preferences.setSpeechRate(rate)
            container.audioFeedback.setSpeechRate(rate)
        }
    }

    fun setSkipUnchangedScenes(skip: Boolean) {
        viewModelScope.launch { container.preferences.setSkipUnchangedScenes(skip) }
    }

    fun setHapticOnHazard(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setHapticOnHazard(enabled) }
    }

    fun stopSpeaking() {
        container.audioFeedback.stopSpeaking()
    }

    fun replayText(text: String) {
        container.audioFeedback.speak(text, priority = SpeechPriority.USER_QUERY, forceSpeak = true)
    }

    fun clearHistory() {
        _history.value = emptyList()
        container.geminiRepository.clearContext()
        FrameAnalyzer.reset()
        _aiStatus.value = LiveAiStatus.Idle
    }

    override fun onCleared() {
        stopMonitoring()
        container.audioFeedback.shutdown()
        super.onCleared()
    }
}
