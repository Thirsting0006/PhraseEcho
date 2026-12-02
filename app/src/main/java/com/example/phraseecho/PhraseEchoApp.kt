package com.example.phraseecho

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application entry point enabling Hilt dependency injection via @HiltAndroidApp.
 */
@HiltAndroidApp
class PhraseEchoApp : Application() {
    
    override fun onCreate() {
        super.onCreate()
        // Application initialized
    }
}
