package app.seb3thehacker.gearslip.surface.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for the JSON contract a WebView renderer speaks. */
class WebUiContractTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test fun `state envelope carries the real snapshot and generation`() {
        val state = SurfaceSnapshot(
            session = SessionSnapshot(SessionPhase.PROJECTING),
            frame = FrameGeometry(800, 480, 30, 160, wireless = true),
            vehicle = "Test car",
            media = MediaSnapshot(title = "A song", artist = "An artist", state = MediaPlaybackState.PLAYING),
            call = CallSnapshot(CallState.INCOMING, CallerSnapshot("A person", "123")),
        )
        val envelope = json.parseToJsonElement(WebUiContract.encodeState(state, 42))

        assertEquals(WebUiContract.VERSION, envelope.jsonObject["version"]!!.jsonPrimitive.int)
        assertEquals(42L, envelope.jsonObject["generation"]!!.jsonPrimitive.long)
        val decoded = json.decodeFromJsonElement(WebUiContract.StateEnvelope.serializer(), envelope)
        assertEquals(SessionPhase.PROJECTING, decoded.snapshot.session.phase)
        assertTrue(decoded.snapshot.frame.wireless)
        assertEquals("A song", decoded.snapshot.media.title)
        assertEquals("A person", decoded.snapshot.call?.caller?.name)
    }

    @Test fun `redacted state hides identity, message bodies and location`() {
        val state = SurfaceSnapshot(
            call = CallSnapshot(CallState.ACTIVE, CallerSnapshot("A person", "123")),
            notifications = NotificationCenterSnapshot(
                history = listOf(NotificationSnapshot("key", 1, "org.app", "An app", "Secret title", "Secret body", 1L)),
            ),
            carData = VehicleSnapshot(location = VehicleLocation(1.0, 2.0, 3f, null, null, null)),
        )
        val encoded = WebUiContract.encodeState(state.redacted(), 7)

        assertFalse(encoded.contains("A person"))
        assertFalse(encoded.contains("Secret title"))
        assertFalse(encoded.contains("Secret body"))
        assertFalse(encoded.contains("\"latitude\""))
    }

    @Test fun `commands decode into the sealed core type`() {
        assertEquals(SurfaceCommand.ExitToCar, WebUiContract.decodeCommand("""{"name":"exitToCar"}"""))
        assertEquals(
            SurfaceCommand.SetAudioTransport(true),
            WebUiContract.decodeCommand("""{"name":"setAudioTransport","pipe":true}"""),
        )
        assertEquals(
            SurfaceCommand.RequestFocus(false),
            WebUiContract.decodeCommand("""{"name":"requestFocus","projected":false}"""),
        )
        assertEquals(
            SurfaceCommand.SendKey(KeyCodes.MEDIA_NEXT, true, false),
            WebUiContract.decodeCommand("""{"name":"sendKey","keyCode":87,"down":true,"longPress":false}"""),
        )
        assertEquals(SurfaceCommand.SyncFrame, WebUiContract.decodeCommand("""{"name":"syncFrame"}"""))
    }

    @Test fun `malformed and incomplete commands are refused`() {
        assertNull(WebUiContract.decodeCommand("not json"))
        assertNull(WebUiContract.decodeCommand("""{"name":"unknown"}"""))
        assertNull(WebUiContract.decodeCommand("""{"name":"setAudioTransport"}"""))
        assertNull(WebUiContract.decodeCommand("""{"name":"sendKey","keyCode":87,"down":true}"""))
    }

    @Test fun `key maps survive a round trip and unknown actions are dropped`() {
        val map = KeyMap(mapOf(KeyCodes.HOME to KeyAction.CONSUME, KeyCodes.MEDIA_NEXT to KeyAction.CORE))
        val encoded = WebUiContract.encodeKeyMap(map)
        assertEquals(map, WebUiContract.decodeKeyMap(encoded))
        assertEquals(
            mapOf(KeyCodes.BACK to KeyAction.CORE),
            WebUiContract.decodeKeyMap("""{"bindings":{"4":"core","19":"sideways","x":"consume"}}""")?.bindings,
        )
    }

    @Test fun `version handshake refuses a mismatched page`() {
        assertTrue(WebUiContract.accepts(WebUiContract.VERSION))
        assertFalse(WebUiContract.accepts(WebUiContract.VERSION + 1))
    }

    @Test fun `handshake and privileged calls carry the nonce`() {
        assertEquals(
            WebUiContract.VERSION to "secret",
            WebUiContract.decodeHandshake("""{"version":1,"nonce":"secret"}"""),
        )
        assertEquals("secret", WebUiContract.nonce("""{"name":"syncFrame","nonce":"secret"}"""))
        assertNull(WebUiContract.nonce("""{"name":"syncFrame"}"""))
        assertNull(WebUiContract.decodeHandshake("not json"))
        assertTrue(WebUiContract.noncesEqual("secret", "secret"))
        assertFalse(WebUiContract.noncesEqual("secret", "secrex"))
        assertFalse(WebUiContract.noncesEqual(null, "secret"))
        assertFalse(WebUiContract.noncesEqual("secret", ""))
    }
}
