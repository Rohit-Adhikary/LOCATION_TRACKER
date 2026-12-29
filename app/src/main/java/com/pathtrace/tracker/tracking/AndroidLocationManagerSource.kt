package com.pathtrace.tracker.tracking

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.pathtrace.tracker.data.TrackingConfig
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

class AndroidLocationManagerSource(context: Context) : LocationSource {

    override val engineName: String = "Android LocationManager"

    private val locationManager =
        context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @SuppressLint("MissingPermission")
    override fun locationUpdates(config: TrackingConfig): Flow<LocationSample> = callbackFlow {
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                trySend(LocationSample.fromAndroidLocation(location, "lm"))
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
                // No-op on modern Android versions
            }

            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        val minDist = (config.minDisplacementMeters * 0.5f).coerceAtLeast(1f)
        val registeredProviders = mutableListOf<String>()

        if (locationManager.allProviders.contains(LocationManager.GPS_PROVIDER)) {
            runCatching {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    config.minIntervalMs,
                    minDist,
                    listener,
                    Looper.getMainLooper()
                )
                registeredProviders.add(LocationManager.GPS_PROVIDER)
            }
        }

        if (locationManager.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
            runCatching {
                locationManager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    config.minIntervalMs,
                    minDist,
                    listener,
                    Looper.getMainLooper()
                )
                registeredProviders.add(LocationManager.NETWORK_PROVIDER)
            }
        }

        if (registeredProviders.isEmpty()) {
            close(IllegalStateException("No location providers available on this device."))
        }

        awaitClose {
            locationManager.removeUpdates(listener)
        }
    }
}
