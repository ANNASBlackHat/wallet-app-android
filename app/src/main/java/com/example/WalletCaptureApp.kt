package com.example

import android.app.Application
import com.example.health.HealthCheckWorker
import com.example.notify.WalletNotificationManager

class WalletCaptureApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Never initialize App Check in Application.onCreate(); MainActivity calls configureAppCheck(this, intent).
        WalletNotificationManager.ensureChannels(this)
        HealthCheckWorker.schedulePeriodic(this)
    }
}
