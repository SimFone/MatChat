package org.matchat.core.model

/** One emoji in the SAS comparison (S6): the glyph and its word label. */
data class SasEmoji(val symbol: String, val name: String)

/**
 * State of an emoji (SAS) device-verification attempt. The SDK drives the
 * transitions through a controller delegate; the UI renders whichever state is
 * current (UX-SPEC S6).
 */
sealed interface SasState {
    data object Idle : SasState

    /** Another of this account's devices asks THIS (verified) phone to verify it. */
    data class Incoming(val deviceName: String, val deviceId: String) : SasState

    /** Requested (or an incoming request accepted); waiting for the other device. */
    data object Requested : SasState

    /** Compare these emojis with the other device. */
    data class Comparing(val emojis: List<SasEmoji>) : SasState
    data object Success : SasState

    /** Cancelled, declined, timed out, or failed — the UI offers a retry. */
    data object Cancelled : SasState
}
