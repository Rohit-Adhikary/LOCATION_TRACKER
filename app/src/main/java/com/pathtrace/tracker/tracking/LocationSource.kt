package com.pathtrace.tracker.tracking

import com.pathtrace.tracker.data.TrackingConfig
import kotlinx.coroutines.flow.Flow

enum class PowerMode {
    MOVING,
    STATIONARY
}

interface LocationSource {
    val engineName: String
    fun locationUpdates(
        config: TrackingConfig,
        powerMode: PowerMode = PowerMode.MOVING
    ): Flow<LocationSample>
}
