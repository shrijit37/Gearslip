package app.seb3thehacker.gearslip.surface.api

/**
 * A renderer's own key policy, expressed in plain key codes.
 *
 * A renderer that wants to own specific hard keys declares them here instead of relying on core
 * policy. `CONSUME` claims the key (a trusted renderer suppresses core handling); `CORE` asks the
 * session to keep the key away from the renderer entirely. Keys absent from the map keep the
 * legacy behaviour: the renderer is offered the key and a trusted renderer may consume it.
 */
data class KeyMap(val bindings: Map<Int, KeyAction> = emptyMap())

enum class KeyAction {
    /** The renderer handles this key; a trusted renderer suppresses the core's action. */
    CONSUME,

    /** The core handles this key; do not deliver it to the renderer. */
    CORE,
}
