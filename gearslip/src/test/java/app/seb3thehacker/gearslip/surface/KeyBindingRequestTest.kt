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
            KeyBindingRequest.keycodes(advertised, map),
        )
    }

    @Test fun `no map keeps the advertised list unchanged`() {
        assertEquals(listOf(KeyCodes.BACK), KeyBindingRequest.keycodes(listOf(KeyCodes.BACK), null))
    }
}
