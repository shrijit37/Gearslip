package app.seb3thehacker.gearslip.surface.web

import app.seb3thehacker.gearslip.surface.api.WebUiContract
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keeps the bundled demo pages in step with the JSON contract they speak. */
class WebAssetsTest {

    private val assets = File("src/main/assets/web")

    @Test fun `the bundled page has its script and stylesheet`() {
        assertTrue(assets.resolve("index.html").isFile)
        assertTrue(assets.resolve("app.js").isFile)
        assertTrue(assets.resolve("style.css").isFile)
    }

    @Test fun `every demo button sends a command the core accepts`() {
        val html = assets.resolve("index.html").readText()
        val commands = Regex("""data-command="([a-zA-Z]+)"""").findAll(html).map { it.groupValues[1] }.toSet()
        val allowed = setOf("sendKey", "requestFocus", "syncFrame")
        assertTrue("demo page has no command buttons", commands.isNotEmpty())
        assertTrue("demo exposes commands the surface refuses: $commands", commands.all { it in allowed })
        assertFalse(html.contains("data-command=\"exitToCar\""))
        assertFalse(html.contains("data-command=\"setAudioTransport\""))
        commands.forEach { name ->
            val envelope = when (name) {
                "setAudioTransport" -> """{"name":"$name","pipe":true}"""
                "requestFocus" -> """{"name":"$name","projected":true}"""
                "sendKey" -> """{"name":"$name","keyCode":85,"down":true,"longPress":false}"""
                else -> """{"name":"$name"}"""
            }
            assertTrue("$name is not in the web contract", WebUiContract.decodeCommand(envelope) != null)
        }
    }

    @Test fun `the page receives state as a JSON envelope`() {
        val js = assets.resolve("app.js").readText()
        assertTrue("page does not install the state callback", js.contains("window.gearslipOnState"))
        assertTrue("page does not submit commands", js.contains("GearslipBridge.submitCommand"))
        assertTrue("page does not complete the version handshake", js.contains("GearslipBridge.reportVersion"))
        assertTrue("commands do not carry the session nonce", js.contains("nonce: nonce"))
        assertTrue("page never declares its key map", js.contains("GearslipBridge.declareKeyMap"))
    }

    @Test fun `the bridge pins navigation to the bundled page`() {
        val source = File("src/main/java/app/seb3thehacker/gearslip/surface/web/WebBridge.kt").readText()
        assertTrue("no WebView navigation guard", source.contains("shouldOverrideUrlLoading"))
        assertTrue("navigation is not pinned to the bundled page", source.contains(PAGE_URL))
        assertTrue("subresources are not allowlisted exactly", source.contains("ALLOWED_ASSETS"))
    }

    @Test fun `the preview owns its WebView instead of reparenting the surface`() {
        val source = File("src/main/java/app/seb3thehacker/gearslip/ui/PreviewScreen.kt").readText()
        assertTrue("preview has no owned web host", source.contains("PreviewWebHost"))
        assertFalse("preview reparents the surface WebView", source.contains("selected.webView"))
    }

    private companion object {
        const val PAGE_URL = "file:///android_asset/web/index.html"
    }
}
