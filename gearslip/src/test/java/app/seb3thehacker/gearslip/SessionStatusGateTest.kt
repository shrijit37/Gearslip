package app.seb3thehacker.gearslip

import app.seb3thehacker.gearslip.surface.SessionGenerations
import app.seb3thehacker.gearslip.surface.SessionOwner
import app.seb3thehacker.gearslip.surface.api.SessionPhase
import org.junit.Assert.assertEquals
import org.junit.Test

/** Session headlines and phase only move for the session that owns them. */
class SessionStatusGateTest {

    @Test fun `a generation cannot publish while no session owns the UI`() {
        val before = SessionStatus.state.value
        SessionStatus.failed("Stale", "A late runner callback", 91L)
        assertEquals(before, SessionStatus.state.value)
        // Phone-screen errors have no generation and are still allowed.
        SessionStatus.failed("Accessory missing", "No accessory was reported")
        assertEquals("Accessory missing", SessionStatus.state.value.headline)
    }

    @Test fun `a closed owner cannot publish a hint`() {
        val owner = SessionOwner(SessionGenerations.next())
        SessionStatus.attach(owner)
        try {
            val before = SessionStatus.state.value
            owner.close()
            SessionStatus.stillConnecting(SessionStatus.Link.WIRELESS, owner.generation)
            assertEquals(before, SessionStatus.state.value)
            assertEquals(1, owner.rejected.value)
        } finally {
            SessionStatus.detach(owner)
        }
    }

    @Test fun `a stale generation cannot publish after detach`() {
        val owner = SessionOwner(SessionGenerations.next())
        SessionStatus.attach(owner)
        try {
            SessionStatus.connecting("Connected", owner.generation)
            assertEquals(SessionPhase.CONNECTING, owner.phase.value)
            SessionStatus.failed("Wrong", "Wrong generation", owner.generation + 1)
            assertEquals("Connecting", SessionStatus.state.value.headline)
        } finally {
            SessionStatus.detach(owner)
        }
        val before = SessionStatus.state.value
        SessionStatus.disconnected(owner.generation)
        SessionStatus.stillConnecting(SessionStatus.Link.CABLE, owner.generation)
        assertEquals(before, SessionStatus.state.value)
        assertEquals(1, owner.rejected.value)
    }
}
