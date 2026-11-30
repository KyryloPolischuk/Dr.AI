package com.tacmed.ai

import android.app.Application
import com.tacmed.ai.di.AppContainer
import com.tacmed.ai.notifications.NotificationHelper

/**
 * Application entry point for TacMedAI hosting the Manual DI [AppContainer]
 * and initializing offline notification channels.
 */
class TacMedApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannelCreated(this)
    }
}
