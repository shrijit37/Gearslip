package app.seb3thehacker.gearslip.surface.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * The JSON wire format between the protocol core and an HTML/CSS/JS head-unit surface.
 *
 * This lives in the pure API module so both halves can be tested on the JVM: the core serializes
 * immutable snapshots into [StateEnvelope] values, and the renderer submits commands and key maps
 * back through the same versioned vocabulary. No Android object, View or Bitmap crosses it.
 *
 * A renderer never calls a core singleton. Commands it submits are parsed here into the sealed
 * [SurfaceCommand] type and validated again by the session before they reach the transport, so a
 * bad or stale page cannot control the car.
 */
object WebUiContract {
    /** Bump when a change to [SurfaceSnapshot] or the command vocabulary breaks a renderer. */
    const val VERSION = 1

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Serializable
    data class StateEnvelope(
        val type: String = "state",
        val version: Int = VERSION,
        val generation: Long = 0,
        val snapshot: SurfaceSnapshot = SurfaceSnapshot(),
    )

    /** JS → core: the page echoes the per-attach nonce with the version it reports. */
    @Serializable
    data class HandshakeEnvelope(val version: Int = 0, val nonce: String = "")

    /** JS → core: every page call carries a session-correlation nonce. It is not a secret from
     * page script; the native sink decides which commands a renderer may issue. */
    @Serializable
    data class NonceEnvelope(val nonce: String? = null)

    /** JS → core: one command per message. Missing required fields are rejected, not guessed. */
    @Serializable
    data class CommandEnvelope(
        val name: String = "",
        val keyCode: Int? = null,
        val down: Boolean? = null,
        val longPress: Boolean? = null,
        val pipe: Boolean? = null,
        val projected: Boolean? = null,
    )

    /** JS → core: per-key routing. Object keys are decimal key codes from [KeyCodes]. */
    @Serializable
    data class KeyMapEnvelope(val bindings: Map<String, String> = emptyMap())

    /** Core → JS: the current state of one session. */
    fun encodeState(snapshot: SurfaceSnapshot, generation: Long): String =
        json.encodeToString(StateEnvelope.serializer(), StateEnvelope(generation = generation, snapshot = snapshot))

    /** Core → JS: a renderer's declared key policy, echoed back for diagnostics. */
    fun encodeKeyMap(keyMap: KeyMap): String = json.encodeToString(
        KeyMapEnvelope.serializer(),
        KeyMapEnvelope(keyMap.bindings.mapKeys { (code, _) -> code.toString() }.mapValues { (_, action) -> action.name }),
    )

    /** JS → core: returns null for unknown commands or incomplete messages. Version and nonce
     * checks happen in the handshake, not here. */
    fun decodeCommand(text: String): SurfaceCommand? = runCatching {
        val message = json.decodeFromString(CommandEnvelope.serializer(), text)
        when (message.name) {
            "exitToCar" -> SurfaceCommand.ExitToCar
            "setAudioTransport" -> message.pipe?.let(SurfaceCommand::SetAudioTransport)
            "requestFocus" -> message.projected?.let(SurfaceCommand::RequestFocus)
            "sendKey" -> {
                val code = message.keyCode
                val down = message.down
                val longPress = message.longPress
                if (code != null && down != null && longPress != null) {
                    SurfaceCommand.SendKey(code, down, longPress)
                } else {
                    null
                }
            }
            "syncFrame" -> SurfaceCommand.SyncFrame
            else -> null
        }
    }.getOrNull()

    /** JS → core: unknown key codes and actions are dropped rather than routed by accident. */
    fun decodeKeyMap(text: String): KeyMap? = runCatching {
        val message = json.decodeFromString(KeyMapEnvelope.serializer(), text)
        KeyMap(
            message.bindings.mapNotNull { (code, action) ->
                val keyCode = code.toIntOrNull() ?: return@mapNotNull null
                val parsed = runCatching { KeyAction.valueOf(action.uppercase()) }.getOrNull()
                    ?: return@mapNotNull null
                keyCode to parsed
            }.toMap(),
        )
    }.getOrNull()

    /** Version check for a page handshake; a mismatched page is never given live state. */
    fun accepts(version: Int): Boolean = version == VERSION

    /** Parse a handshake reply. The nonce must still be checked against the live session. */
    fun decodeHandshake(text: String): Pair<Int, String>? = runCatching {
        val message = json.decodeFromString(HandshakeEnvelope.serializer(), text)
        message.version to message.nonce
    }.getOrNull()

    /** Extract the nonce from any page message; null means the call is unauthenticated. */
    fun nonce(text: String): String? = runCatching {
        json.decodeFromString(NonceEnvelope.serializer(), text).nonce
    }.getOrNull()

    /** Constant-time comparison of a session-correlation token; the native command sink, not this
     * page-visible value, is the authorization boundary. */
    fun noncesEqual(supplied: String?, expected: String): Boolean {
        if (supplied == null || expected.isEmpty()) return false
        return MessageDigest.isEqual(
            supplied.toByteArray(StandardCharsets.UTF_8),
            expected.toByteArray(StandardCharsets.UTF_8),
        )
    }
}
