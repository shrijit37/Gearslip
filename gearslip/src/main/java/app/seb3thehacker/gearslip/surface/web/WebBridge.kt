package app.seb3thehacker.gearslip.surface.web

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import app.seb3thehacker.gearslip.GearslipLog
import app.seb3thehacker.gearslip.surface.SurfaceContext
import app.seb3thehacker.gearslip.surface.api.KeyMap
import app.seb3thehacker.gearslip.surface.api.WebUiContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Native half of the HTML/CSS/JS renderer bridge.
 *
 * The WebView loads a bundled, version-pinned page. It observes the session's immutable snapshot
 * through [SurfaceContext] and sends commands back through [SurfaceContext.commandSink]; it never
 * touches a core singleton or a transport directly. Every entry point from JavaScript is wrapped:
 * a bad or hostile page can log an error but cannot end a drive.
 */
internal class WebBridge(context: android.content.Context) {
    val webView: WebView = WebView(context.applicationContext).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        setBackgroundColor(Color.BLACK)
        addJavascriptInterface(JsApi(), "GearslipBridge")
        loadUrl("file:///android_asset/web/index.html")
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var collector: Job? = null

    /** A renderer's key policy, if the page declared one, for [WebSurface.keyMap]. */
    @Volatile var declaredKeyMap: KeyMap? = null
        private set

    /** Start publishing one session's state. Safe to call again after a detach. */
    fun attach(context: SurfaceContext, generation: Long) {
        collector?.cancel()
        collector = scope.launch {
            context.snapshot.collectLatest { snapshot ->
                val json = WebUiContract.encodeState(snapshot, generation)
                callPage("gearslipOnState", json)
            }
        }
        callPage("gearslipOnSession", """{"generation":$generation,"version":${WebUiContract.VERSION}}""")
    }

    /** Stop publishing; keep the WebView so the phone preview still shows the last state. */
    fun detach() {
        collector?.cancel()
        collector = null
    }

    /** Forward input decoded from the car to the page, in negotiated frame coordinates. */
    fun input(json: String) = callPage("gearslipOnInput", json)

    private fun callPage(function: String, json: String) {
        val script = "window.$function && $function(${jsString(json)})"
        main.post { runCatching { webView.evaluateJavascript(script, null) } }
    }

    /** A JSON string literal, so quoting in page data cannot inject JavaScript. */
    private fun jsString(value: String): String = buildString {
        append('"')
        for (char in value) when (char) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(char)
        }
        append('"')
    }

    private inner class JsApi {
        @JavascriptInterface
        fun submitCommand(json: String) {
            val command = WebUiContract.decodeCommand(json)
            if (command == null) {
                GearslipLog.w("web-ui: refused command from page")
                return
            }
            runCatching { surfaceContext?.commandSink?.submit(command) }
                .onFailure { GearslipLog.w("web-ui: command rejected: ${it.message}") }
        }

        @JavascriptInterface
        fun declareKeyMap(json: String) {
            val map = WebUiContract.decodeKeyMap(json)
            if (map == null) {
                GearslipLog.w("web-ui: refused key map from page")
                return
            }
            declaredKeyMap = map
        }
    }

    /** Set while a session is attached; the command sink itself enforces trust and generation. */
    @Volatile private var surfaceContext: SurfaceContext? = null

    fun setContext(context: SurfaceContext?) {
        surfaceContext = context
    }
}
