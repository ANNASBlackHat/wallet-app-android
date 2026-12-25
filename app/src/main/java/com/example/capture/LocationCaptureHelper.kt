package com.example.capture

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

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

    /**
     * Reverse-geocodes [lat]/[lng] into a human-readable address string, or null if unavailable.
     */
    suspend fun reverseGeocodeAddress(context: Context, lat: Double, lng: Double): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return try {
            val address: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                withTimeoutOrNull(4_000L) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses.firstOrNull())
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        })
                    }
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
                }
            }
            address?.let { addr ->
                addr.getAddressLine(0)?.takeIf { it.isNotBlank() }
                    ?: listOfNotNull(addr.thoroughfare, addr.subLocality, addr.locality)
                        .filter { it.isNotBlank() }
                        .joinToString(", ")
                        .takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
