package app.seb3thehacker.gearslip.car

/**
 * The vehicle-data half of one session.
 *
 * One instance is created with a [SessionOwner]'s generation and is the only thing allowed to
 * publish vehicle readings for that session. A callback that outlives its session must present the
 * old generation and is refused; it can no longer overwrite a newer session's snapshot.
 */
class VehicleSessionState(val generation: Long) {

    /** Mutations refused because the caller's generation is stale or this session was closed. */
    @Volatile var rejected: Int = 0
        private set

    @Volatile private var closed = false

    @Synchronized fun authorize(expectedGeneration: Long?): Boolean {
        if (!closed && expectedGeneration == generation) return true
        rejected++
        return false
    }

    @Synchronized fun close() {
        closed = true
    }
}
