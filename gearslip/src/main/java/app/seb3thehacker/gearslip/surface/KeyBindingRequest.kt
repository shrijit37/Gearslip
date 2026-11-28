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
    fun keycodes(advertised: List<Int>, map: KeyMap?): List<Int> =
        (advertised + map?.bindings?.keys.orEmpty()).distinct()
}
