package com.example.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.PreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NudgeAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val expenseId = intent.getStringExtra(WalletNotificationManager.EXTRA_EXPENSE_ID) ?: return
        val amount = intent.getDoubleExtra("amount", 0.0)
        val merchant = intent.getStringExtra("merchant").orEmpty().ifBlank { "Payment" }
        val guess = intent.getStringExtra("guess").orEmpty().ifBlank { "Uncategorized" }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                WalletNotificationManager.showCapturePromptIfCalm(
                    context = context,
                    expenseId = expenseId,
                    amount = amount,
                    merchant = merchant,
                    bestGuess = guess,
                    prefs = PreferencesStore(context)
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
