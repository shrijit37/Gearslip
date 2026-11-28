package app.seb3thehacker.gearslip

import app.seb3thehacker.gearslip.surface.SessionOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Stable adapter for the attached session's focus state.
 *
 * The mutable state and exit handler live in one [SessionOwner] per session; this object only
 * mirrors its value into a single stable flow, so collectors acquired before a session swap keep
 * receiving updates. Mutations require the generation pinned by the caller; a stale session cannot
 * change focus or ask the car to take the screen back after a newer session attached.
 */
object CarFocus {

    private val projectedFlow = MutableStateFlow(true)
    val projected: StateFlow<Boolean> = projectedFlow.asStateFlow()

    @Volatile private var owner: SessionOwner? = null
    @Volatile private var generation = -1L
    private var collector: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default)

    val currentGeneration: Long get() = generation

    @Synchronized fun attach(owner: SessionOwner) {
        this.owner = owner
        this.generation = owner.generation
        collector?.cancel()
        collector = scope.launch {
            owner.projected.collect { value ->
                // A collector cancelled by a swap must not publish the old owner's focus.
                synchronized(this@CarFocus) {
                    if (this@CarFocus.owner === owner) projectedFlow.value = value
                }
            }
        }
    }

    @Synchronized fun detach(owner: SessionOwner) {
        if (this.owner === owner) {
            collector?.cancel()
            collector = null
            owner.close()
            this.owner = null
            generation = -1L
            projectedFlow.value = true
        }
    }

    /** Installs the native exit handler on the current session only. */
    fun setExitHandler(expectedGeneration: Long, handler: (() -> Unit)?) {
        val current = owner ?: return
        current.setExitHandler(expectedGeneration, handler)
    }

    /** Asks the car to show its own interface. Does nothing for a stale or absent session. */
    fun exitToCar(expectedGeneration: Long) {
        val current = owner ?: return
        current.requestExit(expectedGeneration)
    }

    internal fun set(expectedGeneration: Long, projected: Boolean) {
        val current = owner ?: return
        current.setProjected(expectedGeneration, projected)
    }

}
