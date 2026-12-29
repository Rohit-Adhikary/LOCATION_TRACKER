package com.pathtrace.tracker.tracking

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.pathtrace.tracker.data.TrackingConfig
import com.pathtrace.tracker.data.TrackingPreset
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class FusedLocationSource(context: Context) : LocationSource {

    override val engineName: String = "Play Services (Fused)"

    private val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)

    @SuppressLint("MissingPermission")
    override fun locationUpdates(config: TrackingConfig): Flow<LocationSample> = callbackFlow {
        val priority = when (config.preset) {
            TrackingPreset.BATTERY_SAVER -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
            else -> Priority.PRIORITY_HIGH_ACCURACY
        }

        val request = LocationRequest.Builder(priority, config.minIntervalMs)
            .setMinUpdateIntervalMillis((config.minIntervalMs / 2L).coerceAtLeast(1_000L))
            .setMinUpdateDistanceMeters(config.minDisplacementMeters * 0.5f)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                for (location in result.locations) {
                    trySend(LocationSample.fromAndroidLocation(location, "fused"))
                }
            }
        }

        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            .addOnFailureListener { error ->
                close(error)
            }

        awaitClose {
            client.removeLocationUpdates(callback)
        }
    }
}
