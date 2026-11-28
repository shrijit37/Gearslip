package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.surface.api.KeyAction
import app.seb3thehacker.gearslip.surface.api.KeyCodes
import app.seb3thehacker.gearslip.surface.api.KeyMap
import org.junit.Assert.assertEquals
import org.junit.Test

/** Keys a renderer declares must also be requested from the head unit. */
class KeyBindingRequestTest {

    @Test fun `declared keys are merged and deduplicated`() {
        val advertised = listOf(KeyCodes.BACK, KeyCodes.HOME)
        val map = KeyMap(
            mapOf(
                KeyCodes.HOME to KeyAction.CORE,
                KeyCodes.MEDIA_NEXT to KeyAction.CONSUME,
            ),
        )
        assertEquals(
            listOf(KeyCodes.BACK, KeyCodes.HOME, KeyCodes.MEDIA_NEXT),
            KeyBindingRequest.keycodes(advertised, emptyList(), map, trusted = true),
        )
    }

    @Test fun `an untrusted renderer cannot request keys outside the allowlist`() {
        val map = KeyMap(mapOf(999 to KeyAction.CONSUME, KeyCodes.BACK to KeyAction.CONSUME))
        assertEquals(
            listOf(KeyCodes.BACK, KeyCodes.HOME),
            KeyBindingRequest.keycodes(
                advertised = listOf(KeyCodes.BACK, KeyCodes.HOME),
                coreDefaults = emptyList(),
                map,
                trusted = false,
            ),
        )
    }

    @Test fun `core defaults count as allowed for an untrusted renderer`() {
        val map = KeyMap(mapOf(KeyCodes.MEDIA_NEXT to KeyAction.CONSUME))
        assertEquals(
            listOf(KeyCodes.MEDIA_NEXT),
            KeyBindingRequest.keycodes(emptyList(), listOf(KeyCodes.MEDIA_NEXT), map, trusted = false),
        )
    }

    @Test fun `a trusted renderer's declared keys are bounded`() {
        val map = KeyMap((1000 until 1100).associateWith { KeyAction.CONSUME })
        assertEquals(64, KeyBindingRequest.keycodes(emptyList(), emptyList(), map, trusted = true).size)
    }

    @Test fun `repeated declarations do not consume the key budget`() {
        val map = KeyMap(mapOf(700 to KeyAction.CONSUME, 701 to KeyAction.CONSUME))
        val repeated = List(100) { 700 to KeyAction.CONSUME }.toMap() + map.bindings
        assertEquals(
            setOf(700, 701),
            KeyBindingRequest.keycodes(emptyList(), emptyList(), KeyMap(repeated), trusted = true).toSet(),
        )
    }

    @Test fun `no map keeps the advertised list unchanged`() {
        assertEquals(
            listOf(KeyCodes.BACK),
            KeyBindingRequest.keycodes(listOf(KeyCodes.BACK), emptyList(), null, trusted = false),
        )
    }
}
