package com.example.health

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.capture.CaptureListenerService

class BootAndUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            HealthChecker.requestListenerRebind(context)
            HealthCheckWorker.schedulePeriodic(context)
            CaptureListenerService.enqueueProcessing(context)
        }
    }
}
