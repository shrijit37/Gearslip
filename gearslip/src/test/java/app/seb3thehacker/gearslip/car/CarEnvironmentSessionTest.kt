package app.seb3thehacker.gearslip.car

import app.seb3thehacker.gearslip.Insets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Environment values must not cross a session boundary. */
class CarEnvironmentSessionTest {

    private val session = EnvironmentSessionState(21)

    @Before fun startFromTheCar() {
        CarSettings.init(InMemoryContext())
    }

    private fun <T> attached(body: () -> T): T {
        CarEnvironment.attach(session)
        return try {
            body()
        } finally {
            CarEnvironment.detach(session)
        }
    }

    @Test fun `a stale generation cannot change geometry vehicle or insets`() = attached {
        assertTrue(CarEnvironment.setDisplay(800, 480, 160, 21))
        assertEquals(800, CarEnvironment.frame.value.width)
        assertFalse(CarEnvironment.setDisplay(1920, 1080, 160, 22))
        assertEquals(800, CarEnvironment.frame.value.width)
        assertFalse(CarEnvironment.setVehicle("Other", Insets.NONE, 22))
        assertFalse(CarEnvironment.setInsets(Insets(1, 2, 3, 4), 22))
        assertEquals("", CarEnvironment.vehicle.value)
        assertEquals(Insets.NONE, CarEnvironment.insets.value)
        assertEquals(3, session.rejected)
    }

    @Test fun `a closed session refuses its own generation`() = attached {
        session.close()
        assertFalse(CarEnvironment.setSensorNight(true, 21))
        assertEquals(1, session.rejected)
    }

    @Test fun `the car's night signal survives a session swap`() {
        assertTrue(CarEnvironment.setSensorNight(true))
        CarEnvironment.attach(session)
        assertTrue(CarEnvironment.darkOutside.value)
        CarEnvironment.detach(session)
        assertTrue(CarEnvironment.darkOutside.value)
        CarEnvironment.setSensorNight(null)
    }

    @Test fun `geometry written with no session does not leak into the next one`() {
        assertTrue(CarEnvironment.setDisplay(1234, 567, 240))
        CarEnvironment.attach(session)
        assertEquals(800, CarEnvironment.frame.value.width)
        assertEquals(480, CarEnvironment.frame.value.height)
        assertEquals(CarSettings.effectiveDensity(160), CarEnvironment.frame.value.densityDpi)
        CarEnvironment.detach(session)
    }

    @Test fun `detach clears only the session being removed`() {
        CarEnvironment.attach(session)
        assertTrue(CarEnvironment.setVehicle("Clio", Insets.NONE, 21))
        val newer = EnvironmentSessionState(22)
        CarEnvironment.attach(newer)
        assertTrue(CarEnvironment.setVehicle("Golf", Insets.NONE, 22))
        CarEnvironment.detach(session) // superseded: must not clear the newer session's values
        assertEquals("Golf", CarEnvironment.vehicle.value)
        CarEnvironment.detach(newer)
        assertEquals("", CarEnvironment.vehicle.value)
    }
}
