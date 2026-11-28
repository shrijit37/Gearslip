package app.seb3thehacker.gearslip.car

import app.seb3thehacker.gearslip.Protobuf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Raw sensor rows must not leak from a finished session into the next one. */
class CarSensorsSessionTest {

    private fun batch(type: Int) = Protobuf.bytesField(type, Protobuf.varintField(1, 42))

    @Test fun `stale and closed sessions cannot publish readings`() {
        val session = SensorSessionState(31)
        CarSensors.attach(session)
        try {
            assertTrue(CarSensors.onDiscovered(listOf(3), 31))
            assertTrue(CarSensors.onEvent(batch(3), 31))
            assertEquals(1, CarSensors.readings.value.size)
            assertFalse(CarSensors.onEvent(batch(3), 32))
            assertFalse(CarSensors.clear(32))
            assertEquals(1, CarSensors.readings.value.size)
            session.close()
            assertFalse(CarSensors.onEvent(batch(3), 31))
            assertEquals(3, session.rejected)
        } finally {
            CarSensors.detach(session)
        }
    }

    @Test fun `a new session starts clean`() {
        val old = SensorSessionState(33)
        CarSensors.attach(old)
        CarSensors.onDiscovered(listOf(3), 33)
        CarSensors.detach(old)
        assertTrue(CarSensors.readings.value.isEmpty())
        assertFalse(CarSensors.onEvent(batch(3), 33)) // no session: a generation cannot publish
        assertTrue(CarSensors.readings.value.isEmpty())

        val current = SensorSessionState(34)
        CarSensors.attach(current)
        try {
            assertFalse(CarSensors.onDiscovered(listOf(3), 33))
            assertTrue(CarSensors.onDiscovered(listOf(3), 34))
            assertEquals(1, CarSensors.readings.value.size)
            assertEquals(1, current.rejected)
        } finally {
            CarSensors.detach(current)
        }
    }
}
