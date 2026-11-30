package app.seb3thehacker.gearslip.surface.web

import android.content.Context
import android.webkit.WebView
import app.seb3thehacker.gearslip.GearslipLog
import app.seb3thehacker.gearslip.protocol.TouchPoint
import app.seb3thehacker.gearslip.surface.FrameSource
import app.seb3thehacker.gearslip.surface.HeadunitSurface
import app.seb3thehacker.gearslip.surface.HeadunitSurfaces
import app.seb3thehacker.gearslip.surface.SurfaceCapability
import app.seb3thehacker.gearslip.surface.SurfaceContext
import app.seb3thehacker.gearslip.surface.VideoSpec
import app.seb3thehacker.gearslip.surface.api.CommandSink
import app.seb3thehacker.gearslip.surface.api.KeyAction
import app.seb3thehacker.gearslip.surface.api.KeyCodes
import app.seb3thehacker.gearslip.surface.api.KeyMap
import app.seb3thehacker.gearslip.surface.api.SurfaceCommand

/**
 * The first in-process HTML/CSS/JS head-unit surface.
 *
 * P1 establishes the stable core ↔ page link: the page renders [SurfaceContext.snapshot] and sends
 * commands through the session's validated sink. It deliberately declares no frame capability, so
 * the car keeps receiving the placeholder H.264 while the bridge and demo pages are proven on the
 * phone's renderer preview. Adding a frame source is the next phase, not part of this link.
 */
class WebSurface(context: Context) : HeadunitSurface {
    override val id: String = "web-demo"
    override val capabilities: Set<SurfaceCapability> =
        setOf(SurfaceCapability.TOUCH, SurfaceCapability.KEYS)

    /** The same WebView is embedded in the phone preview, so a driver can see the live link. */
    val webView: WebView get() = bridge.webView

    private val bridge = WebBridge(context)
    private var generation: Long = 0L

    override fun attach(context: SurfaceContext, spec: VideoSpec): FrameSource? {
        generation = HeadunitSurfaces.generation()
        // A page can issue renderer commands, not car-affecting ones. The global sink still checks
        // trust, generation and session state; this narrows what the page can even ask for.
        val scoped = object : SurfaceContext by context {
            override val commandSink = CommandSink { command ->
                when (command) {
                    SurfaceCommand.SyncFrame, is SurfaceCommand.RequestFocus -> context.commandSink.submit(command)
                    is SurfaceCommand.SendKey -> {
                        if (command.keyCode in MEDIA_KEYS) context.commandSink.submit(command)
                        else GearslipLog.w("web-ui: refused key ${command.keyCode} from page")
                    }
                    SurfaceCommand.ExitToCar, is SurfaceCommand.SetAudioTransport ->
                        GearslipLog.w("web-ui: refused car-affecting command from page: $command")
                }
            }
        }
        bridge.attach(scoped, generation)
        return null
    }

    private companion object {
        val MEDIA_KEYS = setOf(
            KeyCodes.MEDIA_PLAY_PAUSE, KeyCodes.MEDIA_STOP, KeyCodes.MEDIA_NEXT,
            KeyCodes.MEDIA_PREVIOUS, KeyCodes.MEDIA_PLAY, KeyCodes.MEDIA_PAUSE,
        )
    }

    override fun detach() {
        bridge.detach()
    }

    override fun onFocus(projected: Boolean) {
        bridge.input("""{"type":"focus","projected":$projected}""")
    }

    override fun onTouch(action: Int, actionIndex: Int, points: List<TouchPoint>) {
        val encoded = points.joinToString(prefix = "[", postfix = "]") {
            """{"id":${it.id},"x":${it.x},"y":${it.y}}"""
        }
        bridge.input("""{"type":"touch","action":$action,"actionIndex":$actionIndex,"points":$encoded}""")
    }

    override fun onKey(keyCode: Int, down: Boolean, longPress: Boolean): Boolean {
        bridge.input("""{"type":"key","keyCode":$keyCode,"down":$down,"longPress":$longPress}""")
        // The page's declared CONSUME bindings are the native-side decision: the runner merges
        // keyMap() into the car's key policy and only a handled edge suppresses core handling.
        return bridge.declaredKeyMap?.bindings?.get(keyCode) == KeyAction.CONSUME
    }

    override fun onRotate(delta: Int) {
        bridge.input("""{"type":"rotate","delta":$delta}""")
    }

    override fun keyMap(): KeyMap? = bridge.declaredKeyMap

    /** Retire the WebView when this surface is removed from the registry. */
    fun dispose() = bridge.dispose()
}
