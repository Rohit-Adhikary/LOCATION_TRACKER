package com.pathtrace.tracker.tracking

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.pathtrace.tracker.data.EnginePreference

object LocationSourceFactory {

    fun isPlayServicesAvailable(context: Context): Boolean {
        val status = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        }.getOrDefault(ConnectionResult.SERVICE_MISSING)
        return status == ConnectionResult.SUCCESS
    }

    fun create(context: Context, preference: EnginePreference): LocationSource {
        return when (preference) {
            EnginePreference.LOCATION_MANAGER -> AndroidLocationManagerSource(context)
            EnginePreference.AUTO -> {
                if (isPlayServicesAvailable(context)) {
                    FusedLocationSource(context)
                } else {
                    AndroidLocationManagerSource(context)
                }
            }
        }
    }
}
