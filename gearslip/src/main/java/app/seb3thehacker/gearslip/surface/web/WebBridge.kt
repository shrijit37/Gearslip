package app.seb3thehacker.gearslip.surface.web

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import app.seb3thehacker.gearslip.GearslipLog
import app.seb3thehacker.gearslip.surface.SurfaceContext
import app.seb3thehacker.gearslip.surface.api.KeyMap
import app.seb3thehacker.gearslip.surface.api.WebUiContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.util.UUID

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
        // Android injects bound JS interfaces into every document a WebView loads. Pin navigation
        // to the bundled page so a future link or redirect cannot hand command access to another
        // document, and force a fresh handshake whenever the page is reloaded.
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                val blocked = url != PAGE_URL
                if (blocked) GearslipLog.w("web-ui: blocked navigation to $url")
                return blocked
            }

            /** Covers subresources and POST navigations, which the URL callback does not see. */
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                if (!url.startsWith("file:///android_asset/web/")) {
                    GearslipLog.w("web-ui: blocked subresource $url")
                    return WebResourceResponse(
                        "text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)),
                    )
                }
                return null
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url != PAGE_URL) return
                acceptedGeneration = -1L
                declaredKeyMap = null
                // Keep latestState: a handshake after a reload must be able to replay the
                // snapshot already encoded for this session instead of waiting for a change.
                val generation = sessionGeneration
                if (generation >= 0L) {
                    callPage(
                        "gearslipOnSession",
                        """{"generation":$generation,"version":${WebUiContract.VERSION},"nonce":"$nonce"}""",
                    )
                }
            }
        }
        addJavascriptInterface(JsApi(), "GearslipBridge")
        loadUrl(PAGE_URL)
    }

    private companion object {
        const val PAGE_URL = "file:///android_asset/web/index.html"
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var collector: Job? = null

    /** The session this bridge is currently serving; -1 means no live session. */
    @Volatile private var sessionGeneration: Long = -1L
    /** Set only after the page reports a compatible contract version and this session's nonce. */
    @Volatile private var acceptedGeneration: Long = -1L
    /** A fresh secret per attach; every privileged page call must echo it. */
    @Volatile private var nonce: String = ""
    @Volatile private var disposed: Boolean = false
    /** Most recent encoded state, replayed once when a compatible page finishes its handshake. */
    @Volatile private var latestState: String? = null

    /** A renderer's key policy, if the page declared one, for [WebSurface.keyMap]. */
    @Volatile var declaredKeyMap: KeyMap? = null
        private set

    /** Start publishing one session's state. Safe to call again after a detach. */
    fun attach(context: SurfaceContext, generation: Long) {
        collector?.cancel()
        sessionGeneration = generation
        acceptedGeneration = -1L
        nonce = UUID.randomUUID().toString()
        latestState = null
        declaredKeyMap = null
        collector = scope.launch {
            context.snapshot.collectLatest { snapshot ->
                val json = WebUiContract.encodeState(snapshot, generation)
                latestState = json
                if (acceptedGeneration == generation) callPage("gearslipOnState", json)
            }
        }
        // The page must report its version and nonce back before live state is delivered.
        callPage(
            "gearslipOnSession",
            """{"generation":$generation,"version":${WebUiContract.VERSION},"nonce":"$nonce"}""",
        )
    }

    /** Stop publishing; keep the WebView so the phone preview still shows the last state. */
    fun detach() {
        collector?.cancel()
        collector = null
        sessionGeneration = -1L
        acceptedGeneration = -1L
        nonce = ""
        latestState = null
        declaredKeyMap = null
    }

    /** Release the WebView and bridge scope when this surface is truly retired, not per session. */
    fun dispose() {
        if (disposed) return
        disposed = true
        detach()
        scope.cancel()
        main.removeCallbacksAndMessages(null)
        webView.destroy()
    }

    private fun isAccepted(): Boolean =
        !disposed && sessionGeneration >= 0 && acceptedGeneration == sessionGeneration

    private fun hasNonce(json: String): Boolean = nonce.isNotEmpty() && WebUiContract.nonce(json) == nonce

    /** Forward input decoded from the car to the page, in negotiated frame coordinates. */
    fun input(json: String) = callPage("gearslipOnInput", json)

    private fun callPage(function: String, json: String) {
        if (disposed) return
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
        /** The page's first call: no state and no commands until it echoes version and nonce. */
        @JavascriptInterface
        fun reportVersion(json: String) {
            val generation = sessionGeneration
            if (generation < 0L) {
                GearslipLog.w("web-ui: version reported outside a session")
                return
            }
            val handshake = WebUiContract.decodeHandshake(json)
            when {
                handshake == null || !WebUiContract.accepts(handshake.first) -> {
                    acceptedGeneration = -1L
                    GearslipLog.w("web-ui: refused page contract; expected v${WebUiContract.VERSION}")
                }
                handshake.second != nonce -> {
                    acceptedGeneration = -1L
                    GearslipLog.w("web-ui: refused handshake with a stale nonce")
                }
                else -> {
                    acceptedGeneration = generation
                    // Replay the snapshot encoded before the handshake landed.
                    latestState?.let { callPage("gearslipOnState", it) }
                }
            }
        }

        @JavascriptInterface
        fun submitCommand(json: String) {
            if (!isAccepted() || !hasNonce(json)) {
                GearslipLog.w("web-ui: refused command before a valid handshake")
                return
            }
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
            if (!isAccepted() || !hasNonce(json)) {
                GearslipLog.w("web-ui: refused key map before a valid handshake")
                return
            }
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
