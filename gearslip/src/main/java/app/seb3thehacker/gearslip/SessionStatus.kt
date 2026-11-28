package app.seb3thehacker.gearslip

import app.seb3thehacker.gearslip.surface.SessionOwner
import app.seb3thehacker.gearslip.surface.api.SessionPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the phone UI shows about the current car session.
 *
 * [GearslipRunner] reports progress here as it moves through the handshake, so the UI reads
 * a plain state instead of parsing log lines. A failure stays on screen until the next
 * attach starts, so the reason is still there when the user picks the phone back up.
 */
object SessionStatus {

    enum class Phase { IDLE, CONNECTING, PROJECTING, FAILED, DISCONNECTED }

    /** [stuckOn] is set when connecting has gone on too long: the cable or Wi-Fi, for what to try. */
    data class Snapshot(val phase: Phase, val headline: String, val detail: String, val stuckOn: Link? = null)

    enum class Link { CABLE, WIRELESS }

    @Volatile private var owner: SessionOwner? = null
    /** Makes [owner] the authoritative phase owner for this session. */
    @Synchronized fun attach(owner: SessionOwner) {
        this.owner = owner
    }

    /** Closes the owner at session end; later phase writes from it are refused. */
    @Synchronized fun detach(owner: SessionOwner) {
        if (this.owner === owner) {
            owner.close()
            this.owner = null
        }
    }

    /**
     * Reports the phase to the owner using the generation presented by the caller.
     *
     * Phone-screen errors carry no generation and still update the visible snapshot; a runner that
     * presents a generation without owning a session must be refused, just as it is for the other
     * session owners. Otherwise a late callback in the gap between detach and the next attach can
     * overwrite what the phone UI is showing.
     */
    private fun ownedPhase(phase: SessionPhase, expectedGeneration: Long?): Boolean {
        val current = owner ?: return expectedGeneration == null
        // Phone-screen errors have no generation: they still update the snapshot but do not claim
        // to advance the session-owned phase.
        val expected = expectedGeneration ?: return true
        return current.setPhase(expected, phase)
    }

    private val flow = MutableStateFlow(
        Snapshot(
            Phase.IDLE,
            "Not connected",
            "Plug into the car's USB port, or connect wirelessly. Gearslip opens by itself when the car answers.",
        ),
    )

    val state: StateFlow<Snapshot> = flow

    fun connecting(stage: String, expectedGeneration: Long? = null) = synchronized(this) {
        if (!ownedPhase(SessionPhase.CONNECTING, expectedGeneration)) return@synchronized
        flow.value = Snapshot(Phase.CONNECTING, "Connecting", stage)
    }

    /** Still connecting after [GearslipRunner]'s patience ran out: Home says what to try. */
    fun stillConnecting(link: Link, expectedGeneration: Long? = null) = synchronized(this) {
        // A phone-UI hint has no generation and is still allowed; a runner hint must own a live
        // session, otherwise a late callback can update the hint after detach.
        if (expectedGeneration != null && owner?.owns(expectedGeneration) != true) return@synchronized
        val now = flow.value
        if (now.phase == Phase.CONNECTING) flow.value = now.copy(stuckOn = link)
    }

    fun projecting(expectedGeneration: Long? = null) = synchronized(this) {
        if (!ownedPhase(SessionPhase.PROJECTING, expectedGeneration)) return@synchronized
        flow.value = Snapshot(Phase.PROJECTING, "Projecting", "Streaming to the head unit.")
    }

    fun failed(headline: String, detail: String, expectedGeneration: Long? = null) = synchronized(this) {
        if (!ownedPhase(SessionPhase.FAILED, expectedGeneration)) return@synchronized
        flow.value = Snapshot(Phase.FAILED, headline, detail)
    }

    /** Keeps an earlier failure visible: a rejection is followed by a disconnect every time. */
    fun disconnected(expectedGeneration: Long? = null) = synchronized(this) {
        if (flow.value.phase == Phase.FAILED) return@synchronized
        if (!ownedPhase(SessionPhase.DISCONNECTED, expectedGeneration)) return@synchronized
        flow.value = Snapshot(Phase.DISCONNECTED, "Disconnected", "The head unit is no longer connected.")
    }
}
