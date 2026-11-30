package app.seb3thehacker.gearslip.ui

import android.content.Context
import android.webkit.WebView
import app.seb3thehacker.gearslip.GearslipLog
import app.seb3thehacker.gearslip.SessionStatus
import app.seb3thehacker.gearslip.car.CarData
import app.seb3thehacker.gearslip.car.CarEnvironment
import app.seb3thehacker.gearslip.surface.SurfaceContext
import app.seb3thehacker.gearslip.surface.api.CommandSink
import app.seb3thehacker.gearslip.surface.api.FrameGeometry
import app.seb3thehacker.gearslip.surface.api.LinkType
import app.seb3thehacker.gearslip.surface.api.ScreenInsets
import app.seb3thehacker.gearslip.surface.api.SessionPhase
import app.seb3thehacker.gearslip.surface.api.SessionSnapshot
import app.seb3thehacker.gearslip.surface.api.SurfaceSnapshot
import app.seb3thehacker.gearslip.surface.api.VehicleLocation
import app.seb3thehacker.gearslip.surface.api.VehicleSnapshot
import app.seb3thehacker.gearslip.surface.web.WebBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The renderer preview owns its own WebView: a WebView has one parent, so the surface's WebView
 * cannot be moved into Compose without losing its host when the screen closes. This host feeds the
 * page the same JSON contract from the phone's live connection and car flows, but its command sink
 * goes nowhere — a preview must never control a real drive.
 */
internal class PreviewWebHost(context: Context) {
    val webView: WebView = WebView(context)
    private val bridge = WebBridge(context, webView)

    fun start() = bridge.attach(PreviewSurfaceContext, 0L)
    fun stop() = bridge.detach()
}

private object PreviewSurfaceContext : SurfaceContext {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val session: StateFlow<SessionStatus.Snapshot> = SessionStatus.state
    override val frame: StateFlow<CarEnvironment.Frame> = CarEnvironment.frame
    override val insets = CarEnvironment.insets
    override val night: StateFlow<Boolean> = CarEnvironment.darkOutside
    override val carData: StateFlow<CarData.Snapshot> = CarData.state
    override val vehicle: StateFlow<String> = CarEnvironment.vehicle

    override val snapshot: StateFlow<SurfaceSnapshot> = combine(
        session, frame, carData,
    ) { state, size, data ->
        val location = data.location
        SurfaceSnapshot(
            session = SessionSnapshot(
                phase = SessionPhase.valueOf(state.phase.name),
                stuckOn = state.stuckOn?.let { LinkType.valueOf(it.name) },
            ),
            frame = FrameGeometry(size.width, size.height, 30, size.densityDpi, false),
            insets = ScreenInsets(insets.value.top, insets.value.bottom, insets.value.left, insets.value.right),
            night = night.value,
            vehicle = vehicle.value,
            carData = VehicleSnapshot(
                speedMps = data.speedMps,
                odometerKm = data.odometerKm,
                fuelPercent = data.fuelPercent,
                rangeKm = data.rangeKm,
                fuelLow = data.fuelLow,
                compassDegrees = data.compassDegrees,
                location = location?.let {
                    VehicleLocation(
                        latitude = it.latitude,
                        longitude = it.longitude,
                        accuracyMeters = it.accuracyMeters,
                        altitudeMeters = it.altitudeMeters,
                        speedMps = it.speedMps,
                        bearingDegrees = it.bearingDegrees,
                    )
                },
            ),
        )
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), SurfaceSnapshot())

    override val commandSink = CommandSink { command ->
        GearslipLog.w("web-ui preview: ignored $command")
    }
}
