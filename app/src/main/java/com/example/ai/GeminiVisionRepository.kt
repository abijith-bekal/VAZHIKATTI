package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.data.MonitoringMode
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class VisionAnalysisResult(
    val summary: String,
    val urgency: String, // CRITICAL, HIGH, NORMAL, LOW
    val sceneChanged: Boolean,
    val shouldSpeak: Boolean,
    val detectedText: String,
    val objects: List<String>
)

sealed interface AiCallResult<out T> {
    data class Success<T>(val data: T) : AiCallResult<T>
    data class Error(val message: String, val isOffline: Boolean = false) : AiCallResult<Nothing>
}

class GeminiVisionRepository(private val context: Context) {

    companion object {
        private const val TAG = "GeminiVisionRepo"
        private const val PRIMARY_MODEL = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private const val MAX_CONTEXT_TURNS = 8
    }

    private val transientStatusRegex = Regex("\\b(?:429|503|504)\\b")
    private val nonTransientStatusRegex = Regex("\\b(?:400|401|403)\\b")
    private val transientPhrases = listOf(
        "unavailable", "overloaded", "high demand", "resource exhausted",
        "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
    )

    private val systemPrompt = content {
        text(
            "You are PiSight, a calm, accurate visual assistant for smart glasses worn by a visually impaired user. " +
                "Prioritize physical safety (approaching vehicles, stairs, curbs, wet floors, obstacles). " +
                "Give clock-face or left/center/right spatial directions when helpful. " +
                "Read signs, bus destination boards, shop names, and notices verbatim when visible. " +
                "Keep spoken summaries crisp (1 to 2 natural sentences). Never invent details you cannot see."
        )
    }

    private val frameSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(
                description = "Concise 1-2 sentence spoken description tailored for a visually impaired user"
            ),
            "urgency" to Schema.enumeration(
                values = listOf("CRITICAL", "HIGH", "NORMAL", "LOW"),
                description = "CRITICAL for immediate hazards, HIGH for readable signs or key changes, NORMAL for useful scene updates, LOW for unchanged minor views"
            ),
            "sceneChanged" to Schema.boolean(
                description = "True if the scene meaningfully changed from the previous observation"
            ),
            "shouldSpeak" to Schema.boolean(
                description = "True if this update merits interrupting or speaking aloud right now"
            ),
            "detectedText" to Schema.string(
                description = "Verbatim text read from signs, bus boards, or printed notices; empty string if none"
            ),
            "objects" to Schema.array(
                items = Schema.string(),
                description = "Key visible objects or landmarks (max 6)"
            )
        )
    )

    private fun structuredConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = frameSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryStructuredModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = structuredConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackStructuredModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = structuredConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val primaryChatModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = textConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackChatModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = textConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private val environmentalContext = mutableListOf<Content>()
    private var lastSceneSummary: String = ""

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || nonTransientStatusRegex.containsMatchIn(message)) {
                return false
            }
            return transientStatusRegex.containsMatchIn(message) ||
                transientPhrases.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; failing over to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; failing over to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun ensureFirebaseInitialized(): Boolean {
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context) != null
            } else {
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "FirebaseApp.initializeApp failed", e)
            false
        }
    }

    suspend fun analyzeFrame(
        bitmap: Bitmap,
        mode: MonitoringMode,
        forceSpeak: Boolean = false
    ): AiCallResult<VisionAnalysisResult> {
        if (!ensureFirebaseInitialized()) {
            return AiCallResult.Error(
                message = "Firebase is not configured in this APK. Make sure app/google-services.json is included when building the app."
            )
        }
        if (!isNetworkAvailable()) {
            return AiCallResult.Error(
                message = "No internet connection. Frame monitoring paused to avoid failed uploads.",
                isOffline = true
            )
        }

        val promptText = buildString {
            append("Mode: ${mode.title}. ${mode.instruction} ")
            if (lastSceneSummary.isNotBlank() && !forceSpeak) {
                append("Previous scene summary: \"$lastSceneSummary\". ")
                append("Mark sceneChanged=false and shouldSpeak=false if nothing meaningfully new appeared. ")
            } else {
                append("The user explicitly requested a fresh description, so set shouldSpeak=true. ")
            }
        }

        val input = content {
            image(bitmap)
            text(promptText)
        }

        return try {
            val rawJson = runWithFallback(primaryStructuredModel, fallbackStructuredModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(input).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (rawJson.isBlank()) {
                return AiCallResult.Error("Gemini returned an empty frame analysis.")
            }

            val json = JSONObject(rawJson)
            val summary = json.optString("summary", "").trim()
            val urgency = json.optString("urgency", "NORMAL").uppercase()
            val sceneChanged = json.optBoolean("sceneChanged", true)
            val shouldSpeak = if (forceSpeak) true else json.optBoolean("shouldSpeak", sceneChanged)
            val detectedText = json.optString("detectedText", "").trim()
            val objectsJson = json.optJSONArray("objects")
            val objects = buildList {
                if (objectsJson != null) {
                    for (i in 0 until objectsJson.length()) {
                        val item = objectsJson.optString(i).trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }

            if (summary.isNotBlank()) {
                lastSceneSummary = summary
            }

            AiCallResult.Success(
                VisionAnalysisResult(
                    summary = summary.ifBlank { "No notable details detected in this frame." },
                    urgency = urgency,
                    sceneChanged = sceneChanged,
                    shouldSpeak = shouldSpeak,
                    detectedText = detectedText,
                    objects = objects
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Frame analysis timed out", e)
            AiCallResult.Error("Frame analysis timed out. Will retry on next interval.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Frame analysis failed", e)
            AiCallResult.Error(e.localizedMessage ?: "Gemini frame analysis failed.")
        }
    }

    suspend fun askAssistant(
        question: String,
        mode: MonitoringMode,
        latestFrame: Bitmap?,
        onStreamingDelta: (String) -> Unit = {}
    ): AiCallResult<String> {
        if (!ensureFirebaseInitialized()) {
            return AiCallResult.Error(
                message = "Firebase is not configured in this APK. Make sure app/google-services.json is included when building the app."
            )
        }
        if (!isNetworkAvailable()) {
            return AiCallResult.Error(
                message = "Internet is unavailable. Please check your mobile data or Wi-Fi connection.",
                isOffline = true
            )
        }

        val enrichedPrompt = buildString {
            append("[Mode: ${mode.title}] ")
            if (lastSceneSummary.isNotBlank() && latestFrame == null) {
                append("[Last observed scene: $lastSceneSummary] ")
            }
            append(question.trim())
        }

        val userContent = content("user") {
            if (latestFrame != null) {
                image(latestFrame)
            }
            text(enrichedPrompt)
        }

        return try {
            val reply = runWithFallback(primaryChatModel, fallbackChatModel) { model ->
                val chat = model.startChat(history = environmentalContext.toList())
                val accumulated = StringBuilder()
                chat.sendMessageStream(userContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        onStreamingDelta(accumulated.toString())
                    }
                }
                accumulated.toString()
            }

            if (reply.isBlank()) {
                AiCallResult.Error("Gemini returned an empty response.")
            } else {
                environmentalContext.add(content("user") { text(question.trim()) })
                environmentalContext.add(content("model") { text(reply) })
                while (environmentalContext.size > MAX_CONTEXT_TURNS * 2) {
                    environmentalContext.removeAt(0)
                }
                AiCallResult.Success(reply)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Assistant query timed out", e)
            AiCallResult.Error("Response timed out. Please ask again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Assistant query failed", e)
            AiCallResult.Error(e.localizedMessage ?: "Assistant request failed.")
        }
    }

    fun clearContext() {
        environmentalContext.clear()
        lastSceneSummary = ""
    }
}
