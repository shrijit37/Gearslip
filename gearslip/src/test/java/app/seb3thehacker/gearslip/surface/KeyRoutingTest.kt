package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.surface.api.KeyAction
import app.seb3thehacker.gearslip.surface.api.KeyCodes
import app.seb3thehacker.gearslip.surface.api.KeyMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A renderer's own key map must not weaken the trusted/untrusted boundary. */
class KeyRoutingTest {

    private val back = KeyCodes.BACK

    @Test fun `without a map the legacy trusted consume rule applies`() {
        assertTrue(KeyRouting.decide(back, true, null, true).consumed)
        assertFalse(KeyRouting.decide(back, true, null, true).allowCore)
        assertTrue(KeyRouting.decide(back, true, null, false).allowCore)
        assertTrue(KeyRouting.decide(back, false, null, true).allowCore)
    }

    @Test fun `a core binding is never delivered to the renderer`() {
        val map = KeyMap(mapOf(back to KeyAction.CORE))
        val decision = KeyRouting.decide(back, true, map, handledBySurface = true)
        assertFalse(decision.deliverToSurface)
        assertTrue(decision.allowCore)
        assertFalse(decision.consumed)
    }

    @Test fun `an untrusted consume binding still lets the core act`() {
        val map = KeyMap(mapOf(back to KeyAction.CONSUME))
        val decision = KeyRouting.decide(back, false, map, handledBySurface = true)
        assertTrue(decision.deliverToSurface)
        assertTrue(decision.allowCore)
        assertFalse(decision.consumed)
    }

    @Test fun `a trusted consume binding suppresses core handling`() {
        val map = KeyMap(mapOf(back to KeyAction.CONSUME))
        val decision = KeyRouting.decide(back, true, map, handledBySurface = true)
        assertTrue(decision.deliverToSurface)
        assertFalse(decision.allowCore)
        assertTrue(decision.consumed)
    }

    @Test fun `a renderer that does not handle its own claimed key falls through`() {
        val map = KeyMap(mapOf(back to KeyAction.CONSUME))
        val decision = KeyRouting.decide(back, true, map, handledBySurface = false)
        assertTrue(decision.allowCore)
        assertFalse(decision.consumed)
    }

    @Test fun `unbound keys keep the default route`() {
        val map = KeyMap(mapOf(KeyCodes.HOME to KeyAction.CORE))
        assertEquals(
            KeyRouting.decide(back, true, null, true),
            KeyRouting.decide(back, true, map, true),
        )
    }
}
