package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.car.EnvironmentSessionState
import app.seb3thehacker.gearslip.car.SensorSessionState
import app.seb3thehacker.gearslip.car.VehicleSessionState
import app.seb3thehacker.gearslip.surface.api.SessionPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * The single owner of mutable session state.
 *
 * One instance is created per session with a generation. Every mutation must present that
 * generation, so work started by a previous session (including a renderer that kept a reference)
 * cannot change the state of a newer one. Plug-ins only ever receive read-only snapshots; they
 * never hold this owner.
 */
object SessionGenerations {
    private val counter = AtomicLong()
    fun next(): Long = counter.incrementAndGet()
}

class SessionOwner(val generation: Long) {

    /** Vehicle readings belong to this session; stale callbacks cannot rewrite them. */
    val vehicleData = VehicleSessionState(generation)

    /** Raw sensor readings belong to this session; stale batches are refused. */
    val sensors = SensorSessionState(generation)

    /** Environment values belong to this session; stale car callbacks cannot rewrite them. */
    val environment = EnvironmentSessionState(generation)

    private val _phase = MutableStateFlow(SessionPhase.IDLE)
    val phase: StateFlow<SessionPhase> = _phase.asStateFlow()

    private val _projected = MutableStateFlow(true)
    val projected: StateFlow<Boolean> = _projected.asStateFlow()

    /** Count of refused mutations; the core can log a spike as evidence of a stale session. */
    private val _rejected = MutableStateFlow(0)
    val rejected: StateFlow<Int> = _rejected.asStateFlow()

    @Synchronized fun setPhase(expectedGeneration: Long, phase: SessionPhase): Boolean {
        if (!authorized(expectedGeneration)) return false
        _phase.value = phase
        return true
    }

    @Synchronized fun setProjected(expectedGeneration: Long, projected: Boolean): Boolean {
        if (!authorized(expectedGeneration)) return false
        _projected.value = projected
        return true
    }

    @Volatile private var exitHandler: (() -> Unit)? = null
    private val exitLock = Any()

    /** Installs the core's exit-to-car handler for this session only. */
    @Synchronized fun setExitHandler(expectedGeneration: Long, handler: (() -> Unit)?) {
        if (authorized(expectedGeneration)) exitHandler = handler
    }

    /** Asks the car to show its own interface; refused once this session is closed. */
    fun requestExit(expectedGeneration: Long): Boolean = synchronized(exitLock) {
        // Authorize under the owner monitor but use a separate lock for dispatch so close() cannot
        // clear the handler between authorization and invocation. The owner monitor itself is never
        // held while calling the core's exit handler, which may re-enter this owner.
        val handler = synchronized(this) {
            if (!authorized(expectedGeneration)) return@synchronized null
            exitHandler
        } ?: return@synchronized false
        handler()
        true
    }

    /** Ends this session: later mutations are refused even if the generation happens to match. */
    fun close() = synchronized(exitLock) {
        synchronized(this) {
            closed = true
            exitHandler = null
        }
    }

    @Volatile private var closed = false

    /** Non-mutating ownership check, for gates that only read state. */
    fun isActive(expectedGeneration: Long): Boolean = !closed && expectedGeneration == generation

    /** Whether [expectedGeneration] still owns this session; refusals are counted. */
    fun owns(expectedGeneration: Long): Boolean {
        if (isActive(expectedGeneration)) return true
        _rejected.update { it + 1 }
        return false
    }

    private fun authorized(expectedGeneration: Long): Boolean = owns(expectedGeneration)
}
