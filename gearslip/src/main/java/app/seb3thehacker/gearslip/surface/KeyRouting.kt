package app.seb3thehacker.gearslip.surface

import app.seb3thehacker.gearslip.surface.api.KeyAction
import app.seb3thehacker.gearslip.surface.api.KeyMap

/**
 * Pure key routing for one renderer.
 *
 * The runner owns the car's key policy, but a renderer may declare its own [KeyMap]. Deciding here
 * keeps the ordering testable without Android: a `CORE` binding is never delivered to a renderer;
 * a `CONSUME` binding suppresses core handling only for a trusted renderer that actually handled
 * the key; an unbound key keeps the legacy consume-first behaviour.
 */
object KeyRouting {

    data class Decision(
        val deliverToSurface: Boolean,
        val allowCore: Boolean,
        val consumed: Boolean,
    )

    fun decide(keyCode: Int, trusted: Boolean, map: KeyMap?, handledBySurface: Boolean): Decision =
        when (map?.bindings?.get(keyCode)) {
            KeyAction.CORE -> Decision(
                deliverToSurface = false,
                allowCore = true,
                consumed = false,
            )
            KeyAction.CONSUME -> {
                val consumed = trusted && handledBySurface
                Decision(
                    deliverToSurface = true,
                    // An untrusted renderer can never suppress the core's media/call actions.
                    allowCore = !consumed,
                    consumed = consumed,
                )
            }
            else -> {
                val consumed = trusted && handledBySurface
                Decision(
                    deliverToSurface = true,
                    allowCore = !consumed,
                    consumed = consumed,
                )
            }
        }
}
