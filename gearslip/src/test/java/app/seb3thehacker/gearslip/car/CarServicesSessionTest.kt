package app.seb3thehacker.gearslip.car

import app.seb3thehacker.gearslip.surface.SessionGenerations
import app.seb3thehacker.gearslip.surface.SessionOwner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hosted-service teardown belongs to the session that started it. */
class CarServicesSessionTest {

    private val owner = SessionOwner(SessionGenerations.next())

    @Test fun `a generation is refused while no session owns the services`() {
        assertFalse(CarServices.owns(owner.generation))
        // App-lifecycle teardown carries no generation and stays allowed.
        assertTrue(CarServices.owns(null))
    }

    @Test fun `a closed or stale generation cannot tear down a newer session`() {
        CarServices.attach(owner)
        try {
            assertTrue(CarServices.owns(owner.generation))
            assertFalse(CarServices.owns(owner.generation + 1))
        // A read-only gate must not record a stale caller as a refused mutation.
        assertEquals(0, owner.rejected.value)
            owner.close()
            assertFalse(CarServices.owns(owner.generation))
        } finally {
            CarServices.detach(owner)
        }
        assertFalse(CarServices.owns(owner.generation))
    }
}
