package com.example.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.BuildConfig
import com.example.data.PreferencesStore
import com.example.data.local.LocalCaptureStatus
import com.example.data.local.RawCaptureEntity
import com.example.data.local.SnifferEventEntity
import com.example.data.local.WalletLocalDatabase
import com.example.pipeline.ProcessCapturesWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID

class CaptureListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val notification = sbn.notification ?: return
        val flags = notification.flags

        Log.d(TAG, "onNotificationPosted package=${sbn.packageName} key=${sbn.key}")

        // Skip group summaries and ongoing notifications
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) {
            Log.d(TAG, "skip group-summary package=${sbn.packageName}")
            return
        }
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) {
            Log.d(TAG, "skip ongoing package=${sbn.packageName}")
            return
        }

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_SUB_TEXT))?.toString().orEmpty()

        val sourcePackage = sbn.packageName.orEmpty()
        if (sourcePackage == applicationContext.packageName) {
            Log.d(TAG, "skip self-notification package=$sourcePackage")
            return
        }
        if (sourcePackage.isBlank() || (title.isBlank() && text.isBlank())) {
            Log.d(TAG, "skip blank package/text package=$sourcePackage")
            return
        }

        val postedAt = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val sbnKey = sbn.key.orEmpty()

        serviceScope.launch {
            val prefs = PreferencesStore(applicationContext)
            val db = WalletLocalDatabase.getInstance(applicationContext)

            // Update heartbeat on any notification seen
            prefs.updateHeartbeat(System.currentTimeMillis())

            // Debug-only capture sniffer log
            if (BuildConfig.DEBUG) {
                db.snifferDao().insert(
                    SnifferEventEntity(
                        sourcePackage = sourcePackage,
                        sbnKey = sbnKey,
                        title = title.take(500),
                        text = text.take(4000),
                        postedAt = postedAt
                    )
                )
                db.snifferDao().trimOld()
            }

            // Stage 1: strict package allowlist filter
            val allowlist = prefs.getAllowlistPackages()
            if (sourcePackage !in allowlist) {
                Log.d(TAG, "allowlist skip package=$sourcePackage")
                return@launch
            }
            Log.d(TAG, "allowlist hit package=$sourcePackage")

            // Insert into Room outbox BEFORE requesting location so a slow/killed GPS never loses a capture
            val captureId = UUID.randomUUID().toString()
            val row = RawCaptureEntity(
                id = captureId,
                sourcePackage = sourcePackage,
                sbnKey = sbnKey,
                title = title.take(500),
                text = text.take(4000),
                postedAt = postedAt,
                status = LocalCaptureStatus.NEW
            )
            db.rawCaptureDao().insertIfAbsent(row)
            Log.d(TAG, "capture staged captureId=$captureId package=$sourcePackage")

            // One-shot balanced location with 8s timeout
            val loc = LocationCaptureHelper.getOneShotLocation(applicationContext, timeoutMs = 8_000L)
            if (loc != null) {
                db.rawCaptureDao().updateLocation(captureId, loc.lat, loc.lng, loc.accuracyM, loc.ageMs)
                Log.d(
                    TAG,
                    "location ok captureId=$captureId lat=${loc.lat} lng=${loc.lng} " +
                        "accuracyM=${loc.accuracyM} ageMs=${loc.ageMs}"
                )
            } else {
                Log.w(TAG, "location unavailable captureId=$captureId")
            }

            enqueueProcessing(applicationContext)
            Log.d(TAG, "processing enqueued captureId=$captureId")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        private const val TAG = "CaptureListener"
        private const val WORK_NAME = "wallet_process_captures"

        fun enqueueProcessing(context: android.content.Context) {
            val request = OneTimeWorkRequestBuilder<ProcessCapturesWorker>().build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
