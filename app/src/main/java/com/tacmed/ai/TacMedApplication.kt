package com.tacmed.ai

import android.app.Application
import com.tacmed.ai.di.AppContainer
import com.tacmed.ai.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Application entry point for TacMedAI hosting the Manual DI [AppContainer],
 * offline notification channels, and asynchronous background pre-warming of the on-device LLM.
 */
class TacMedApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannelCreated(this)
        // Pre-warm the on-device ONNX semantic neural network on Dispatchers.IO during splash screen
        container.onnxSemanticEngine.prewarmAsync(appScope)
    }
}
