package com.fueltrack.app.track

import com.fueltrack.app.data.LiveTrip
import com.fueltrack.app.data.TrackerStatus
import kotlinx.coroutines.flow.MutableStateFlow

object TrackerState {
    val live = MutableStateFlow(LiveTrip())
    val status = MutableStateFlow(TrackerStatus.STOPPED)
    val lastError = MutableStateFlow<String?>(null)

    fun reset() {
        live.value = LiveTrip()
        status.value = TrackerStatus.STOPPED
    }
}
