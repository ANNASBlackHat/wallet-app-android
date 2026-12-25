package com.example.capture

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

data class CapturedLocation(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float,
    val ageMs: Long
)

object LocationCaptureHelper {
    @SuppressLint("MissingPermission")
    suspend fun getOneShotLocation(context: Context, timeoutMs: Long = 8_000L): CapturedLocation? {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) return null

        val client = LocationServices.getFusedLocationProviderClient(context)
        val cts = CancellationTokenSource()

        val current: Location? = try {
            withTimeoutOrNull(timeoutMs) {
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
            }
        } catch (_: Exception) {
            null
        } finally {
            cts.cancel()
        }

        val resolved = current ?: try {
            client.lastLocation.await()
        } catch (_: Exception) {
            null
        }

        return resolved?.let { loc ->
            val age = (System.currentTimeMillis() - loc.time).coerceAtLeast(0L)
            CapturedLocation(
                lat = loc.latitude,
                lng = loc.longitude,
                accuracyM = loc.accuracy,
                ageMs = age
            )
        }
    }
}
