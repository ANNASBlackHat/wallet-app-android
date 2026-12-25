package com.example.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.Expense
import com.example.data.PreferencesStore
import com.example.data.WalletRepository
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import com.example.R

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val expenseId = intent.getStringExtra(WalletNotificationManager.EXTRA_EXPENSE_ID) ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_CONFIRM_CATEGORY -> {
                        val category = intent.getStringExtra(WalletNotificationManager.EXTRA_CATEGORY) ?: return@launch
                        val repo = WalletRepository(context)
                        val walletId = repo.resolveWalletIdOrNull() ?: return@launch
                        val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                        val doc = db.collection("wallet").document(walletId)
                            .collection("expenses").document(expenseId).get().await()
                        val expense = doc.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        if (expense != null) {
                            repo.confirmExpenseCategory(expense, category, learnMerchant = true)
                            WalletNotificationManager.showSavedConfirmationAndClear(context, expenseId, category)
                        }
                    }
                    ACTION_DISMISS -> {
                        PreferencesStore(context).markNudgeDismissed(expenseId)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_CONFIRM_CATEGORY = "com.example.walletcapture.ACTION_CONFIRM_CATEGORY"
        const val ACTION_DISMISS = "com.example.walletcapture.ACTION_DISMISS"
    }
}
