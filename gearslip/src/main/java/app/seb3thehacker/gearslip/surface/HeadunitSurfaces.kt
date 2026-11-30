package app.seb3thehacker.gearslip.surface

import android.content.Context
import app.seb3thehacker.gearslip.GearslipLog
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Who may see the full session snapshot. External renderers get the redacted view. */
enum class SurfaceTrust { TRUSTED, UNTRUSTED }

/** One surface in a selection, with the generation and trust captured at the same instant. */
data class SurfaceRegistration(
    val id: String,
    val surface: HeadunitSurface,
    val trusted: Boolean,
    val generation: Long,
)

/** Surface, generation and trust captured together, so a swap cannot split them. */
data class SurfaceSelection(
    val surface: HeadunitSurface?,
    val generation: Long,
    val trusted: Boolean,
    /** Additional surfaces routed alongside [surface]; empty for a single-surface app. */
    val others: List<SurfaceRegistration> = emptyList(),
)

/**
 * Composition root for the head-unit surface.
 *
 * The phone app installs one factory at startup; the session asks for a fresh surface when it
 * starts. No reflection or service loading: a new UI is a compile-time implementation of
 * [HeadunitSurface] plus one line in the app. [clear] restores the headless placeholder.
 *
 * Every change bumps [generation] inside the same lock as [select]. A session pins the generation
 * and trust from one [SurfaceSelection] and re-checks the generation before publishing state, so a
 * renderer swapped under a running session cannot publish into the new one. Trust is mandatory at
 * install time: an external renderer cannot make itself trusted by omitting an argument.
 */
object HeadunitSurfaces {
    private val generationCounter = AtomicLong(0)

    @Volatile private var factory: ((Context) -> HeadunitSurface)? = null
    @Volatile private var installed: HeadunitSurface? = null
    @Volatile private var trust = SurfaceTrust.UNTRUSTED
    /** Extra surfaces keyed by a stable id. The primary slot above stays the first surface. */
    private val extras = LinkedHashMap<String, Pair<HeadunitSurface, SurfaceTrust>>()

    /**
     * The last selection, including a factory-produced surface. A factory's result is otherwise
     * local to [select], so a phone-screen reader could only see the headless slot. Published under
     * the same lock as the registration it describes.
     */
    private val _selection = MutableStateFlow<SurfaceSelection?>(null)
    val selection: StateFlow<SurfaceSelection?> = _selection.asStateFlow()

    init {
        _selection.value = select(null)
    }

    /** A renderer must not be registered twice: that would double-deliver every callback. */
    private fun isDuplicate(surface: HeadunitSurface): Boolean =
        installed === surface || extras.values.any { it.first === surface }

    /** Monotonic identity of the current registration. */
    fun generation(): Long = generationCounter.get()

    fun install(factory: ((Context) -> HeadunitSurface)?, trust: SurfaceTrust) = synchronized(this) {
        generationCounter.incrementAndGet()
        this.trust = trust
        installed = null
        this.factory = factory
        _selection.value = select(null)
    }

    /** Returns false when the surface declares an unsupported contract version. */
    fun installSurface(surface: HeadunitSurface?, trust: SurfaceTrust): Boolean = synchronized(this) {
        if (surface != null && isDuplicate(surface)) {
            GearslipLog.w("surface: refusing duplicate primary registration for ${surface.id}")
            return@synchronized false
        }
        if (surface != null && !SurfaceContract.accepts(surface.version)) {
            GearslipLog.w("surface: refusing ${surface.id} v${surface.version}; expected v${SurfaceContract.CURRENT_VERSION}")
            return@synchronized false
        }
        generationCounter.incrementAndGet()
        this.trust = trust
        factory = null
        installed = surface
        _selection.value = select(null)
        true
    }

    /** The instance installed with [installSurface]/[installSurfaceIfAbsent], if any; factories are per session. */
    val current: HeadunitSurface? get() = installed

    /** True when no primary or factory is registered — the same predicate
     * [installSurfaceIfAbsent] uses. Lets callers skip building a renderer that would be refused.
     * Extra registrations do not occupy the primary slot. */
    fun isEmpty(): Boolean = synchronized(this) {
        factory == null && installed == null
    }

    /**
     * Registers an additional surface without displacing the primary one.
     *
     * Every surface gets the same generation discipline as the primary slot: a rejected version
     * is not registered, and a successful change bumps the generation sessions pin.
     */
    fun installSurface(key: String, surface: HeadunitSurface, trust: SurfaceTrust): Boolean = synchronized(this) {
        if (!SurfaceContract.accepts(surface.version)) {
            GearslipLog.w("surface: refusing ${surface.id} v${surface.version}; expected v${SurfaceContract.CURRENT_VERSION}")
            // The caller supplied this instance; give it the same cleanup hook a refused factory
            // surface gets, so a version mismatch cannot leak renderer resources.
            runCatching { surface.detach() }.onFailure {
                GearslipLog.w("surface: detach of refused ${surface.id} failed: ${it.message}")
            }
            return@synchronized false
        }
        // Two keys for one instance would deliver every callback twice; replacing a key would
        // silently drop the old renderer's resources. Callers must clear one key before reusing it.
        if (extras.containsKey(key) || isDuplicate(surface)) {
            GearslipLog.w("surface: refusing duplicate registration for ${surface.id} under $key")
            return@synchronized false
        }
        extras[key] = surface to trust
        generationCounter.incrementAndGet()
        _selection.value = select(null)
        true
    }

    /** Removes one additional surface. The primary selection is untouched. */
    fun clear(key: String) = synchronized(this) {
        if (extras.remove(key) != null) {
            generationCounter.incrementAndGet()
            _selection.value = select(null)
        }
    }

    /** Installs an instance only when nothing is registered, atomically with the check. */
    /** Returns false when the surface declares an unsupported contract version. */
    fun installSurfaceIfAbsent(surface: HeadunitSurface, trust: SurfaceTrust): Boolean = synchronized(this) {
        if (!SurfaceContract.accepts(surface.version)) {
            GearslipLog.w("surface: refusing ${surface.id} v${surface.version}; expected v${SurfaceContract.CURRENT_VERSION}")
            // The caller supplied this instance; give it the same cleanup hook a refused factory
            // surface gets, so a version mismatch cannot leak renderer resources.
            runCatching { surface.detach() }.onFailure {
                GearslipLog.w("surface: detach of refused ${surface.id} failed: ${it.message}")
            }
            return@synchronized false
        }
        if (factory == null && installed == null) {
            generationCounter.incrementAndGet()
            this.trust = trust
            installed = surface
            _selection.value = select(null)
        }
        true
    }

    /**
     * Selects the surface, generation and trust in one critical section.
     *
     * A factory is invoked while holding the lock so a swap cannot pair the newly created surface
     * with the old generation or trust bit.
     */
    fun select(context: Context?): SurfaceSelection = synchronized(this) {
        // Capture identity and trust BEFORE running plug-in code. synchronized is reentrant, so a
        // factory that installs itself from inside invoke() would otherwise pick its own trust.
        val capturedTrusted = trust == SurfaceTrust.TRUSTED
        val capturedExtras = extras.toList()
        val capturedFactory = factory
        val capturedInstalled = installed
        val produced = if (context != null) factory?.invoke(context.applicationContext) else null
        val surface = when {
            produced != null && !SurfaceContract.accepts(produced.version) -> {
                GearslipLog.w("surface: factory produced ${produced.id} v${produced.version}; running headless")
                runCatching { produced.detach() }.onFailure {
                    GearslipLog.w("surface: detach of unsupported ${produced.id} failed: ${it.message}")
                }
                null
            }
            produced != null -> produced
            else -> installed
        }
        val freshGeneration = generationCounter.get()
        val freshExtras = extras.toList()
        // A reentrant change to one extra must not throw away the primary surface or the other
        // extras: scope the invalidation to the slots that actually changed.
        // A reentrantly registered trusted extra changes who may see raw state: fail closed rather
        // than pinning the old primary trust with a newly trusted renderer in the same selection.
        val newTrustedExtra = freshExtras.any { (key, registered) ->
            registered.second == SurfaceTrust.TRUSTED && capturedExtras.toMap()[key]?.second != SurfaceTrust.TRUSTED
        }
        val primaryChanged = (trust == SurfaceTrust.TRUSTED) != capturedTrusted ||
            installed !== capturedInstalled || factory !== capturedFactory || newTrustedExtra
        val selected = SurfaceSelection(
            surface = if (primaryChanged) null else surface,
            generation = freshGeneration,
            // No surface means headless and untrusted, even when the factory was trusted.
            trusted = !primaryChanged && capturedTrusted && surface != null,
            others = freshExtras.map { (key, registered) ->
                SurfaceRegistration(
                    id = key,
                    surface = registered.first,
                    trusted = registered.second == SurfaceTrust.TRUSTED,
                    generation = freshGeneration,
                )
            },
        )
        // Publish the produced surface too: a phone-screen reader must never invoke the factory.
        _selection.value = selected
        selected
    }

    fun clear() = synchronized(this) {
        generationCounter.incrementAndGet()
        trust = SurfaceTrust.UNTRUSTED
        factory = null
        installed = null
        extras.clear()
        _selection.value = select(null)
    }
}
