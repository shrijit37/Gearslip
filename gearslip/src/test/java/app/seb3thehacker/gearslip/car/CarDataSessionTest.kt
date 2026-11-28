package app.seb3thehacker.gearslip.car

import app.seb3thehacker.gearslip.Protobuf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vehicle readings must not cross a session boundary, even from a callback that outlives it. */
class CarDataSessionTest {

    private fun speed(body: ByteArray = Protobuf.varintField(1, 12_500)) =
        Protobuf.bytesField(CarData.SPEED, body)

    private fun <T> withSession(generation: Long, body: (VehicleSessionState) -> T): T {
        val session = VehicleSessionState(generation)
        CarData.attach(session)
        return try {
            body(session)
        } finally {
            CarData.detach(session)
        }
    }

    @Test fun `a stale generation cannot publish or clear readings`() = withSession(7) { owner ->
        assertTrue(CarData.onEvent(speed(), 7))
        assertEquals(12.5f, CarData.state.value.speedMps!!, 0.001f)
        assertFalse(CarData.onEvent(Protobuf.bytesField(CarData.SPEED, Protobuf.varintField(1, 99_999)), 8))
        assertEquals(12.5f, CarData.state.value.speedMps!!, 0.001f)
        assertFalse(CarData.clear(8))
        assertEquals(12.5f, CarData.state.value.speedMps!!, 0.001f)
        assertEquals(2, owner.rejected)
    }

    @Test fun `a closed session refuses writes from its own generation`() = withSession(9) { owner ->
        owner.close()
        assertFalse(CarData.onEvent(speed(), 9))
        assertFalse(CarData.onModel("Clio", "2020", 9))
        assertNull(CarData.model)
        assertNull(CarData.state.value.speedMps)
        assertEquals(2, owner.rejected)
    }

    @Test fun `a new session starts clean and the old generation stays refused`() {
        val old = VehicleSessionState(11)
        CarData.attach(old)
        assertTrue(CarData.onEvent(speed(), 11))
        assertTrue(CarData.onModel("Clio", "2020", 11))
        CarData.detach(old)
        assertNull(CarData.model)
        assertNull(CarData.state.value.speedMps)
        assertFalse(CarData.onEvent(Protobuf.bytesField(CarData.SPEED, Protobuf.varintField(1, 12_500)), 11))
        assertNull(CarData.state.value.speedMps)

        val current = VehicleSessionState(12)
        CarData.attach(current)
        try {
            assertFalse(CarData.onEvent(speed(), 11))
            assertTrue(CarData.onEvent(speed(), 12))
            assertEquals(12.5f, CarData.state.value.speedMps!!, 0.001f)
            assertTrue(CarData.onModel("Golf", "2021", 12))
            assertEquals("Golf", CarData.model?.name)
            assertEquals(1, current.rejected)
        } finally {
            CarData.detach(current)
        }
    }

    @Test fun `detach of a superseded session does not clear the new one`() {
        val old = VehicleSessionState(13)
        CarData.attach(old)
        val current = VehicleSessionState(14)
        CarData.attach(current)
        assertTrue(CarData.onEvent(speed(), 14))
        CarData.detach(old)
        assertEquals(12.5f, CarData.state.value.speedMps!!, 0.001f)
        CarData.detach(current)
    }
}
