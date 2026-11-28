package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.surface.api.KeyMap

/**
 * Pure key-binding request construction.
 *
 * The head unit sends a key only if the session asked for it, so a renderer's declared [KeyMap]
 * must be merged into the request as well as the head unit's advertised list and core defaults.
 * Both CONSUME and CORE bindings name keys somebody will act on.
 */
internal object KeyBindingRequest {
    private const val MAX_DECLARED_KEYS = 64

    /**
     * An untrusted renderer may only ask for keys the car advertised or core already wants;
     * otherwise a plug-in could widen the set of privileged keys the phone requests. A trusted
     * renderer may declare extra keys, bounded so a hostile map cannot bloat the request.
     */
    fun keycodes(
        advertised: List<Int>,
        coreDefaults: List<Int>,
        map: KeyMap?,
        trusted: Boolean,
    ): List<Int> {
        val allowed = (advertised + coreDefaults).toSet()
        val declared = map?.bindings?.keys.orEmpty().let { keys ->
            if (trusted) keys else keys.filter { it in allowed }
        }
        // Deduplicate before applying the cap, so repeated declarations cannot crowd out other
        // keys the renderer actually declared.
        return (advertised + coreDefaults + declared.distinct().take(MAX_DECLARED_KEYS)).distinct()
    }
}
