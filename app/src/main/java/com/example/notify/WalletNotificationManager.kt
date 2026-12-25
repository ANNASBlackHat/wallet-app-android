package com.example.notify

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.app.KeyguardManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppCategories
import com.example.data.Expense
import com.example.data.PreferencesStore
import com.example.data.WibTime

object WalletNotificationManager {
    const val CHANNEL_CAPTURE_PROMPT = "capture_prompt"
    const val CHANNEL_DIGEST = "daily_digest"
    const val CHANNEL_HEALTH = "health_alert"

    const val EXTRA_EXPENSE_ID = "extra_expense_id"
    const val EXTRA_CATEGORY = "extra_category"
    const val EXTRA_NAV_TARGET = "extra_nav_target"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val capturePrompt = NotificationChannel(
            CHANNEL_CAPTURE_PROMPT,
            "Capture Prompts",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Quiet category confirmation prompts at calm moments"
            setShowBadge(false)
        }

        val digest = NotificationChannel(
            CHANNEL_DIGEST,
            "Daily Digest",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Evening summary of pending payments around 21:00 WIB"
        }

        val health = NotificationChannel(
            CHANNEL_HEALTH,
            "Capture Health Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when notification capture may be paused"
        }

        nm.createNotificationChannels(listOf(capturePrompt, digest, health))
    }

    fun hasPostNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    fun scheduleDelayedNudge(context: Context, expense: Expense) {
        val triggerAt = expense.epochMillis + 10 * 60_000L
        val intent = Intent(context, NudgeAlarmReceiver::class.java).apply {
            putExtra(EXTRA_EXPENSE_ID, expense.id)
            putExtra("amount", expense.amount)
            putExtra("merchant", expense.merchant ?: expense.name)
            putExtra("guess", expense.category)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            expense.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
    }

    suspend fun showCapturePromptIfCalm(
        context: Context,
        expenseId: String,
        amount: Double,
        merchant: String,
        bestGuess: String,
        prefs: PreferencesStore
    ) {
        if (!hasPostNotificationPermission(context)) return
        ensureChannels(context)

        // Never interrupt when phone is locked or in pocket; wait for calm unlocked moment
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!power.isInteractive || keyguard.isKeyguardLocked) return

        val dismissed = prefs.getDismissedNudges()
        if (expenseId in dismissed) return
        if (!prefs.canSendNudgeAndRecord()) return

        val notifId = expenseId.hashCode()
        val formattedAmt = WibTime.formatIdr(amount)
        val topTwo = buildTopTwoSuggestions(bestGuess)

        val openDetailIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAV_TARGET, "detail/$expenseId")
        }
        val openDetailPi = PendingIntent.getActivity(
            context,
            notifId + 1,
            openDetailIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_DISMISS
            putExtra(EXTRA_EXPENSE_ID, expenseId)
        }
        val dismissPi = PendingIntent.getBroadcast(
            context,
            notifId + 2,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_CAPTURE_PROMPT)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("$formattedAmt · $merchant")
            .setContentText("$bestGuess?")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(openDetailPi)
            .setDeleteIntent(dismissPi)

        topTwo.forEachIndexed { idx, cat ->
            val chipIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_CONFIRM_CATEGORY
                putExtra(EXTRA_EXPENSE_ID, expenseId)
                putExtra(EXTRA_CATEGORY, cat)
            }
            val chipPi = PendingIntent.getBroadcast(
                context,
                notifId + 10 + idx,
                chipIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, cat, chipPi)
        }
        builder.addAction(0, "Edit", openDetailPi)

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    fun showSavedConfirmationAndClear(context: Context, expenseId: String, category: String) {
        if (!hasPostNotificationPermission(context)) return
        ensureChannels(context)
        val notifId = expenseId.hashCode()
        val builder = NotificationCompat.Builder(context, CHANNEL_CAPTURE_PROMPT)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Saved as $category")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setTimeoutAfter(2500L)
            .setAutoCancel(true)
        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    fun showDailyDigest(context: Context, todayCount: Int, pendingCount: Int) {
        if (!hasPostNotificationPermission(context) || pendingCount <= 0) return
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAV_TARGET, "review")
        }
        val pi = PendingIntent.getActivity(
            context,
            9001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_DIGEST)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Wallet Capture")
            .setContentText("$todayCount payments today, $pendingCount need a look.")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(9001, notification)
    }

    fun showHealthAlert(context: Context) {
        if (!hasPostNotificationPermission(context)) return
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_NAV_TARGET, "health")
        }
        val pi = PendingIntent.getActivity(
            context,
            9002,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_HEALTH)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Wallet Capture")
            .setContentText(context.getString(R.string.capture_paused_alert))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(9002, notification)
    }

    private fun buildTopTwoSuggestions(bestGuess: String): List<String> {
        val primary = if (bestGuess != "Uncategorized") bestGuess else "Groceries"
        val secondary = AppCategories.defaultCategories.first { it != primary && it != "Uncategorized" }
        return listOf(primary, secondary)
    }
}
