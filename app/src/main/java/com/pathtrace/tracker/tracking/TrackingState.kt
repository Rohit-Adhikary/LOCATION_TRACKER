package com.pathtrace.tracker.tracking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TrackingRuntimeState(
    val isTracking: Boolean = false,
    val activeSessionId: Long? = null,
    val startedAtUtcMs: Long = 0L,
    val totalDistanceMeters: Double = 0.0,
    val movingDurationMs: Long = 0L,
    val stoppedDurationMs: Long = 0L,
    val stayArrivedUtcMs: Long = 0L,
    val pointCount: Int = 0,
    val cachedHitCount: Int = 0,
    val rejectedCount: Int = 0,
    val lastAccuracyMeters: Float? = null,
    val lastSpeedMps: Float = 0f,
    val lastLatitude: Double? = null,
    val lastLongitude: Double? = null,
    val lastFixUtcMs: Long? = null,
    val lastUpdateSource: String = "",
    val powerMode: PowerMode = PowerMode.MOVING,
    val activeEngine: String = "",
    val lastError: String? = null
)

object TrackingStateHolder {
    private val _state = MutableStateFlow(TrackingRuntimeState())
    val state: StateFlow<TrackingRuntimeState> = _state.asStateFlow()

    fun update(transform: (TrackingRuntimeState) -> TrackingRuntimeState) {
        _state.value = transform(_state.value)
    }

    fun reset() {
        _state.value = TrackingRuntimeState()
    }
}
