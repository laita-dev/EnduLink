package com.oscar.endulink.platform

import kotlinx.coroutines.flow.StateFlow

expect class LocationProvider() {
    val telemetryFlow: StateFlow<RiderTelemetry>
    val currentTelemetry: RiderTelemetry
    val liveHeadingFlow: StateFlow<Double>
    val hasLiveHeading: Boolean
    fun startTracking()
    fun stopTracking()
    fun setHighPowerMode(enabled: Boolean)
    fun setHeadingFastMode(enabled: Boolean)
}

