package com.example.health

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.PreferencesStore
import com.example.data.WalletRepository
import com.example.data.WibTime
import com.example.notify.WalletNotificationManager
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

class HealthCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = PreferencesStore(applicationContext)
        val lastHeartbeat = prefs.lastHeartbeatMsFlow.first()
        val lastSync = prefs.lastSyncMsFlow.first()
        val status = HealthChecker.inspect(applicationContext, lastHeartbeat, lastSync)

        if (status.notificationAccessEnabled) {
            HealthChecker.requestListenerRebind(applicationContext)
        }
        if (!status.isHealthy) {
            WalletNotificationManager.showHealthAlert(applicationContext)
        }

        // Prefetch current and previous month when signed in
        val repo = WalletRepository(applicationContext)
        val uid = repo.resolveWalletIdOrNull()
        if (uid != null) {
            repo.prefetchRecentMonths(uid)
        }

        // Evening digest around 21:00 WIB if items are pending
        val hourWib = WibTime.hourOfDay(System.currentTimeMillis())
        if (hourWib == 21 && uid != null) {
            val today = System.currentTimeMillis()
            val ym = WibTime.yearMonth(today)
            val snap = try {
                repo.observeExpensesForMonth(uid, ym).first()
            } catch (_: Exception) { null }
            if (snap != null) {
                val todayItems = snap.items.filter { WibTime.isSameWibDay(it.expense.epochMillis, today) }
                val pendingCount = todayItems.count { it.expense.status == "pending" }
                if (pendingCount > 0) {
                    WalletNotificationManager.showDailyDigest(applicationContext, todayItems.size, pendingCount)
                }
            }
        }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_HEALTH_WORK = "wallet_periodic_health_prefetch"

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<HealthCheckWorker>(6, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_HEALTH_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
