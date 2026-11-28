package app.seb3thehacker.gearslip.car

/**
 * The environment half of one session.
 *
 * Geometry, insets, vehicle identity and the night sensor belong to the session that received
 * them. A callback from a closed or superseded session must present its generation and is refused,
 * so it cannot mislay out a newer session's screen.
 */
class EnvironmentSessionState(val generation: Long) {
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
