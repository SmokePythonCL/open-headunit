package com.andrerinas.openheadunit.device

import com.andrerinas.openheadunit.utils.TopwayCarState

/**
 * Suspends projection video via [ProjectionVideoControl] while a Topway / Dongfeng CANbus unit
 * reports reverse gear (`0x7D sub=0x05` bit 1), preventing projection layers from covering the
 * OEM reverse/360 camera overlay.
 */
internal class TopwayReverseCameraHack(
    private val video: ProjectionVideoControl,
) : DeviceHack {
    override val id = ID
    private var active = false
    private var stopped = false
    private var suppression: VideoSuppression? = null

    private val listener = object : TopwayCarState.Listener {
        override fun onTelemetryChanged(telemetry: TopwayCarState.VehicleTelemetryState) {
            if (!active) return
            val inReverse = telemetry.reverseGear == true
            if (inReverse && suppression == null) {
                suppression = video.acquireSuppression("Topway CANbus reverse gear")
            } else if (!inReverse) {
                suppression?.release()
                suppression = null
            }
        }
    }

    override fun start() {
        check(!stopped) { "Stopped Topway reverse hack cannot be restarted" }
        if (active) return
        active = true
        TopwayCarState.registerListener(null, listener)
        if (TopwayCarState.telemetryState.reverseGear == true) {
            suppression = video.acquireSuppression("Topway CANbus reverse gear")
        }
    }

    override fun stop() {
        if (stopped) return
        active = false
        stopped = true
        try {
            TopwayCarState.unregisterListener(listener)
        } finally {
            suppression?.release()
            suppression = null
        }
    }

    companion object {
        const val ID = "topway_dfm.reverse_camera_video"
    }
}
