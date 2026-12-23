/**
 * @author      masjohncook
 * @version     1.0.0
 * @copyright   (C) Copyright 2026
 * @license     None
 * @maintainer  masjohncook
 * @status      Exam starter -- see EXAM.md, Task 4 (Location access)
 */
package com.example.shalatku.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.os.Build
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

// Seam for testability: ShalatkuViewModel depends on this interface, not the concrete
// Play-Services-backed class, so unit tests can substitute a plain in-memory fake.
/**
 * Abstraction over "get the device's last known location" so callers don't
 * depend on a concrete Play Services implementation.
 */
interface LocationSource {
    /**
     * Returns the device's last known location, if available.
     *
     * @return a (latitude, longitude) pair, or null if unavailable/denied.
     */
    suspend fun getLastLocation(): Pair<Double, Double>?

    /**
     * Reverse-geocodes [lat] and [lon] into a human-readable city/region name
     * (e.g. "Yogyakarta, Indonesia"). Returns a fallback string on failure.
     */
    suspend fun getLocationName(lat: Double, lon: Double): String
}

// Device location for the real prayer schedule / Qibla direction. Requires
// ACCESS_COARSE_LOCATION to already be granted by the caller before use.
/**
 * Play-Services-backed [LocationSource] used to power the real prayer
 * schedule and Qibla direction features.
 *
 * EXAM TASK 4 (Location access): fetch the device's location using
 * LocationServices.getFusedLocationProviderClient(context), and use
 * android.location.Geocoder for a readable name. The Play Services Task is
 * bridged with suspendCancellableCoroutine. On failure or denied permission,
 * return null so the caller can use FALLBACK_LOCATION.
 * The ACCESS_COARSE_LOCATION permission request is already wired up in
 * MainActivity.kt.
 *
 * @param context application/activity context used to obtain the fused
 * location provider client.
 */
class LocationProvider(context: Context) : LocationSource {
    private val appContext = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)

    @SuppressLint("MissingPermission")
    /**
     * Exam Task 4: fetch a current position, then try the cached position if
     * no current fix is available.
     *
     * @return a (latitude, longitude) pair, or null on failure/no fix.
     */
    override suspend fun getLastLocation(): Pair<Double, Double>? {
        val granted = appContext.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                appContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) return null

        return try {
            val cancellation = CancellationTokenSource()
            val request = CurrentLocationRequest.Builder()
                .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                .setMaxUpdateAgeMillis(0)
                .setDurationMillis(10_000)
                .build()
            val location = client.getCurrentLocation(request, cancellation.token)
                .awaitLocation { cancellation.cancel() }
            location?.takeUnless { isEmulatorDefaultLocation(it) }
                ?.let { it.latitude to it.longitude }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Exam Task 4: reverse-geocode coordinates with android.location.Geocoder.
     * Falls back to formatted coordinates when no place name is available.
     */
    override suspend fun getLocationName(lat: Double, lon: Double): String {
        if (lat == FALLBACK_LOCATION.first && lon == FALLBACK_LOCATION.second) {
            return "Yogyakarta, Indonesia"
        }
        val fallback = String.format(Locale.US, "%.3f, %.3f", lat, lon)
        return try {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                val address = Geocoder(appContext, Locale.getDefault())
                    .getFromLocation(lat, lon, 1)
                    ?.firstOrNull()
                val place = address?.locality ?: address?.subAdminArea ?: address?.adminArea
                listOfNotNull(place, address?.countryName)
                    .distinct()
                    .joinToString(", ")
                    .ifBlank { fallback }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fallback
        }
    }


    private fun isEmulatorDefaultLocation(location: Location): Boolean =
        (Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") &&
                location.latitude in 37.41..37.43 &&
                location.longitude in -122.10..-122.07

    private suspend fun Task<Location>.awaitLocation(onCancellation: (() -> Unit)? = null): Location? =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { onCancellation?.invoke() }
            addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
            addOnFailureListener { if (continuation.isActive) continuation.resume(null) }
            addOnCanceledListener { if (continuation.isActive) continuation.resume(null) }
        }

    companion object {
        // Fallback used when location permission isn't granted or the fetch fails:
        // Yogyakarta, so the schedule/Qibla features still work out of the box.
        val FALLBACK_LOCATION = -7.7956 to 110.3695
    }
}
