package app.seb3thehacker.gearslip.car

import app.seb3thehacker.gearslip.surface.SessionGenerations
import app.seb3thehacker.gearslip.surface.SessionOwner
import app.seb3thehacker.gearslip.surface.api.KeyCodes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key handling belongs to one session generation, not to every caller that kept a sink. */
class CarKeysSessionTest {

    private val owner = SessionOwner(SessionGenerations.next())

    @Test fun `a generation is refused while no session owns the keys`() {
        assertFalse(CarKeys.onKey(KeyCodes.BACK, true, false, owner.generation))
    }

    @Test fun `a stale generation cannot drive the new session`() {
        CarKeys.attach(owner)
        try {
            assertTrue(CarKeys.onKey(KeyCodes.BACK, true, false, owner.generation))
            assertFalse(CarKeys.onKey(KeyCodes.BACK, true, false, owner.generation + 1))
            // Phone-side keys carry no generation and remain available.
            assertTrue(CarKeys.onKey(KeyCodes.BACK, true, false))
            assertTrue(owner.rejected.value == 1)
        } finally {
            CarKeys.detach(owner)
        }
        assertFalse(CarKeys.onKey(KeyCodes.BACK, true, false, owner.generation))
    }
}
