package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.notify.WalletNotificationManager
import com.example.ui.AppNavigation
import com.example.ui.theme.WalletCaptureTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        val initialNavTarget = intent?.getStringExtra(WalletNotificationManager.EXTRA_NAV_TARGET)
        setContent {
            WalletCaptureTheme {
                AppNavigation(initialNavTarget = initialNavTarget)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}
