package com.fueltrack.app.track

import com.fueltrack.app.data.BandStat
import com.fueltrack.app.data.FuelSource
import com.fueltrack.app.data.LiveTrip
import com.fueltrack.app.data.TrackerStatus
import kotlinx.coroutines.flow.MutableStateFlow

object TrackerState {
    val live = MutableStateFlow(LiveTrip())
    val status = MutableStateFlow(TrackerStatus.STOPPED)
    val lastError = MutableStateFlow<String?>(null)

    /** 本次行程的分段油耗（OBD 模式），行程结束后清空。 */
    val bands = MutableStateFlow<List<BandStat>>(emptyList())
    val fuelSource = MutableStateFlow(FuelSource.NONE)

    fun reset() {
        live.value = LiveTrip()
        status.value = TrackerStatus.STOPPED
        bands.value = emptyList()
        fuelSource.value = FuelSource.NONE
    }
}
