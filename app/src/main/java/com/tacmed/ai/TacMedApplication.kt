package com.tacmed.ai

import android.app.Application
import com.tacmed.ai.di.AppContainer

/**
 * Application entry point for TacMedAI hosting the Manual DI [AppContainer].
 */
class TacMedApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
