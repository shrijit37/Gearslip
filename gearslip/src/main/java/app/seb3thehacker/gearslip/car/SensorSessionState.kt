package app.seb3thehacker.gearslip.car

/** One session's raw sensor readings; stale callbacks cannot publish into a newer session. */
class SensorSessionState(val generation: Long) {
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
