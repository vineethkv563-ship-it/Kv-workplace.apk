package com.example.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class CapturedCoordinate(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val provider: String,
    val capturedAt: Long = System.currentTimeMillis()
)

class LocationEngine(private val context: Context) {

    private val fusedClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    suspend fun captureCurrentLocation(): Result<CapturedCoordinate> {
        if (!hasLocationPermission()) {
            return Result.failure(SecurityException("Location permission not granted"))
        }

        // Try active FusedLocationProvider fix first
        val freshFix = fetchFusedCurrentLocation()
        if (freshFix != null) {
            return Result.success(
                CapturedCoordinate(
                    latitude = freshFix.latitude,
                    longitude = freshFix.longitude,
                    accuracyMeters = freshFix.accuracy,
                    provider = freshFix.provider ?: "fused"
                )
            )
        }

        // Fallback to Fused lastLocation
        val lastFused = fetchFusedLastLocation()
        if (lastFused != null) {
            return Result.success(
                CapturedCoordinate(
                    latitude = lastFused.latitude,
                    longitude = lastFused.longitude,
                    accuracyMeters = lastFused.accuracy,
                    provider = lastFused.provider ?: "fused_cached"
                )
            )
        }

        // Fallback to platform LocationManager providers
        val managerLocation = fetchLocationManagerLastKnown()
        if (managerLocation != null) {
            return Result.success(
                CapturedCoordinate(
                    latitude = managerLocation.latitude,
                    longitude = managerLocation.longitude,
                    accuracyMeters = managerLocation.accuracy,
                    provider = managerLocation.provider ?: "gps_cached"
                )
            )
        }

        return Result.failure(
            IllegalStateException(
                "No GPS fix available from device sensor yet. Enable Location Services or set a location in emulator Extended Controls."
            )
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchFusedCurrentLocation(): Location? =
        suspendCancellableCoroutine { cont ->
            val cts = CancellationTokenSource()
            cont.invokeOnCancellation { cts.cancel() }
            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { loc ->
                    if (cont.isActive) cont.resume(loc)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }

    @SuppressLint("MissingPermission")
    private suspend fun fetchFusedLastLocation(): Location? =
        suspendCancellableCoroutine { cont ->
            fusedClient.lastLocation
                .addOnSuccessListener { loc ->
                    if (cont.isActive) cont.resume(loc)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }

    @SuppressLint("MissingPermission")
    private fun fetchLocationManagerLastKnown(): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        return providers.mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }.minByOrNull { it.accuracy }
    }

    companion object {
        /**
         * Haversine great-circle distance in meters between two WGS84 coordinates.
         */
        fun distanceMeters(
            lat1: Double,
            lng1: Double,
            lat2: Double,
            lng2: Double
        ): Double {
            val earthRadius = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2).pow(2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLng / 2).pow(2.0)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return earthRadius * c
        }
    }
}
