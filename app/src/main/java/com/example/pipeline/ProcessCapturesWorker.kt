package com.example.pipeline

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.PreferencesStore
import com.example.data.WalletRepository
import com.example.data.local.WalletLocalDatabase

class ProcessCapturesWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = WalletLocalDatabase.getInstance(applicationContext)
        val prefs = PreferencesStore(applicationContext)
        val repo = WalletRepository(applicationContext)
        val runner = CapturePipelineRunner(
            context = applicationContext,
            rawCaptureDao = db.rawCaptureDao(),
            repository = repo,
            preferencesStore = prefs
        )
        return try {
            val processed = runner.processAllPending()
            Log.d(TAG, "doWork result=success processed=$processed")
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "doWork result=retry", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "ProcessCapturesWorker"
    }
}
