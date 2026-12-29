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
    override fun locationUpdates(
        config: TrackingConfig,
        powerMode: PowerMode
    ): Flow<LocationSample> = callbackFlow {
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                trySend(LocationSample.fromAndroidLocation(location, "lm"))
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        val registeredProviders = mutableListOf<String>()
        val providers = locationManager.allProviders

        if (powerMode == PowerMode.STATIONARY) {
            // Avoid continuous GPS antenna burn while staying still.
            if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
                runCatching {
                    locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        15_000L,
                        15f,
                        listener,
                        Looper.getMainLooper()
                    )
                    registeredProviders.add(LocationManager.NETWORK_PROVIDER)
                }
            }
            if (providers.contains(LocationManager.PASSIVE_PROVIDER)) {
                runCatching {
                    locationManager.requestLocationUpdates(
                        LocationManager.PASSIVE_PROVIDER,
                        5_000L,
                        10f,
                        listener,
                        Looper.getMainLooper()
                    )
                    registeredProviders.add(LocationManager.PASSIVE_PROVIDER)
                }
            }
        } else {
            val minDist = (config.minDisplacementMeters * 0.5f).coerceAtLeast(1f)
            if (providers.contains(LocationManager.GPS_PROVIDER)) {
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
            if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
                runCatching {
                    locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        (config.minIntervalMs * 2L).coerceAtLeast(4_000L),
                        minDist,
                        listener,
                        Looper.getMainLooper()
                    )
                    registeredProviders.add(LocationManager.NETWORK_PROVIDER)
                }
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
