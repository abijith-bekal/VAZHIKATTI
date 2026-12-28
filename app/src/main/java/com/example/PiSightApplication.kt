package com.example

import android.app.Application
import com.example.ai.GeminiVisionRepository
import com.example.audio.AudioFeedbackManager
import com.example.data.AppPreferences

class AppContainer(application: Application) {
    val preferences = AppPreferences(application)
    val audioFeedback = AudioFeedbackManager(application)
    val geminiRepository = GeminiVisionRepository(application)
}

class PiSightApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // App Check MUST be initialized in MainActivity.onCreate(intent), never here.
        container = AppContainer(this)
    }
}
