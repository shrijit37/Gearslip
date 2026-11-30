package app.seb3thehacker.gearslip.ui

import android.content.Context
import android.webkit.WebView
import app.seb3thehacker.gearslip.GearslipLog
import app.seb3thehacker.gearslip.SessionStatus
import app.seb3thehacker.gearslip.car.CarData
import app.seb3thehacker.gearslip.car.CarEnvironment
import app.seb3thehacker.gearslip.surface.GlobalSources
import app.seb3thehacker.gearslip.surface.SessionState
import app.seb3thehacker.gearslip.surface.SurfaceContext
import app.seb3thehacker.gearslip.surface.api.CommandSink
import app.seb3thehacker.gearslip.surface.web.WebBridge
import kotlinx.coroutines.flow.StateFlow

/**
 * The renderer preview owns its own WebView: a WebView has one parent, so the surface's WebView
 * cannot be moved into Compose without losing its host when the screen closes. This host feeds the
 * page the normal session snapshot from the phone's live flows, with a no-op command sink — a
 * preview must never control a real drive.
 */
internal class PreviewWebHost(context: Context) {
    val webView: WebView = WebView(context)
    private val bridge = WebBridge(context, webView)
    private val previewContext = PreviewSurfaceContext()

    fun start() {
        previewContext.start()
        bridge.attach(previewContext, 0L)
    }

    fun dispose() {
        bridge.dispose()
        previewContext.stop()
    }
}

/** A session-scoped view of the phone's global state, used only by the preview. */
private class PreviewSurfaceContext : SurfaceContext {
    private val state = SessionState(generation = 0L, sources = GlobalSources, trusted = true)

    fun start() = state.start()
    fun stop() = state.stop()

    override val session: StateFlow<SessionStatus.Snapshot> = SessionStatus.state
    override val frame: StateFlow<CarEnvironment.Frame> = CarEnvironment.frame
    override val insets = CarEnvironment.insets
    override val night: StateFlow<Boolean> = CarEnvironment.darkOutside
    override val carData: StateFlow<CarData.Snapshot> = CarData.state
    override val vehicle: StateFlow<String> = CarEnvironment.vehicle
    override val snapshot get() = state.snapshot

    override val commandSink = CommandSink { command ->
        GearslipLog.w("web-ui preview: ignored $command")
    }
}
