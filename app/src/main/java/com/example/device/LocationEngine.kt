package com.example.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.local.GeofenceSiteEntity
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
    val capturedAt: Long = System.currentTimeMillis(),
    val isMock: Boolean = false
)

sealed class CampusValidationOutcome {
    data class InsideCampus(
        val coordinate: CapturedCoordinate,
        val site: GeofenceSiteEntity,
        val distanceMeters: Double
    ) : CampusValidationOutcome()

    data class OutsideCampus(
        val coordinate: CapturedCoordinate,
        val site: GeofenceSiteEntity,
        val distanceMeters: Double,
        val message: String = OUTSIDE_CAMPUS_MESSAGE
    ) : CampusValidationOutcome()

    data class Blocked(
        val reasonCode: String,
        val message: String
    ) : CampusValidationOutcome()

    companion object {
        const val OUTSIDE_CAMPUS_MESSAGE =
            "You are currently outside the authorized campus area. Shift login is available only when you are inside the campus."
    }
}

open class LocationEngine(private val context: Context) {

    private val fusedClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    open fun hasLocationPermission(): Boolean {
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

    open fun isLocationServicesEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        }.getOrDefault(false)
    }

    private fun isMockLocation(location: Location): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            @Suppress("DEPRECATION")
            location.isFromMockProvider
        }
    }

    @SuppressLint("MissingPermission")
    open suspend fun captureCurrentLocation(): Result<CapturedCoordinate> {
        if (!hasLocationPermission()) {
            return Result.failure(
                SecurityException("Location permission denied. Grant Location permission to verify you are inside the authorized campus.")
            )
        }
        if (!isLocationServicesEnabled()) {
            return Result.failure(
                IllegalStateException("GPS / Location Services are disabled. Enable GPS to verify your campus location before shift login.")
            )
        }

        // Try active FusedLocationProvider fix first
        val freshFix = fetchFusedCurrentLocation()
        if (freshFix != null) {
            return Result.success(
                CapturedCoordinate(
                    latitude = freshFix.latitude,
                    longitude = freshFix.longitude,
                    accuracyMeters = freshFix.accuracy,
                    provider = freshFix.provider ?: "fused",
                    isMock = isMockLocation(freshFix)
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
                    provider = lastFused.provider ?: "fused_cached",
                    isMock = isMockLocation(lastFused)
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
                    provider = managerLocation.provider ?: "gps_cached",
                    isMock = isMockLocation(managerLocation)
                )
            )
        }

        return Result.failure(
            IllegalStateException(
                "Unable to verify your GPS location. Ensure GPS has a clear signal and try again inside the authorized campus."
            )
        )
    }

    /**
     * Strict fail-closed campus boundary validation for Shift Login.
     * Never treats missing permission, disabled GPS, poor accuracy, mock locations,
     * or unavailable fixes as proof that the employee is inside the campus.
     */
    suspend fun validateCampusBoundaryForShiftLogin(
        site: GeofenceSiteEntity?
    ): CampusValidationOutcome {
        if (site == null || !site.isActive) {
            return CampusValidationOutcome.Blocked(
                reasonCode = "CAMPUS_NOT_CONFIGURED",
                message = "Authorized company campus boundary is not configured. Contact Super Admin."
            )
        }
        if (!hasLocationPermission()) {
            return CampusValidationOutcome.Blocked(
                reasonCode = "PERMISSION_DENIED",
                message = "Location permission is required for Shift Login. Please allow Location access to confirm you are inside the campus."
            )
        }
        if (!isLocationServicesEnabled()) {
            return CampusValidationOutcome.Blocked(
                reasonCode = "GPS_DISABLED",
                message = "GPS is disabled. Turn on Device Location to verify you are inside the authorized campus."
            )
        }
        val fixResult = captureCurrentLocation()
        val coord = fixResult.getOrElse { err ->
            return CampusValidationOutcome.Blocked(
                reasonCode = "LOCATION_UNAVAILABLE",
                message = err.message ?: "Unable to verify current campus location. Shift login requires a verified GPS fix."
            )
        }
        if (site.blockMockLocations && coord.isMock) {
            return CampusValidationOutcome.Blocked(
                reasonCode = "MOCK_LOCATION_DETECTED",
                message = "Mock or spoofed GPS location detected. Disable mock location apps to log in to your shift."
            )
        }
        if (coord.accuracyMeters <= 0f || coord.accuracyMeters > site.maxAccuracyMeters) {
            return CampusValidationOutcome.Blocked(
                reasonCode = "INACCURATE_GPS",
                message = "GPS reading is too inaccurate (${coord.accuracyMeters.toInt()}m; required <= ${site.maxAccuracyMeters.toInt()}m). Move to an open area inside campus and retry."
            )
        }
        val distance = distanceMeters(coord.latitude, coord.longitude, site.latitude, site.longitude)
        return if (distance <= site.radiusMeters) {
            CampusValidationOutcome.InsideCampus(coord, site, distance)
        } else {
            CampusValidationOutcome.OutsideCampus(
                coordinate = coord,
                site = site,
                distanceMeters = distance,
                message = CampusValidationOutcome.OUTSIDE_CAMPUS_MESSAGE
            )
        }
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
