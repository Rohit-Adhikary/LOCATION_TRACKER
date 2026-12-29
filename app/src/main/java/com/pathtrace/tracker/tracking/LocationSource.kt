package com.pathtrace.tracker.tracking

import com.pathtrace.tracker.data.TrackingConfig
import kotlinx.coroutines.flow.Flow

interface LocationSource {
    val engineName: String
    fun locationUpdates(config: TrackingConfig): Flow<LocationSample>
}
