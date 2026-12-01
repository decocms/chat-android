package cx.deco.android.core.chat

import kotlinx.serialization.Serializable

// The room's call as the room tells it (decocms/chat shared/room.ts, shared/call.ts). The call itself
// (WebRTC, the SFU routes) is features/call; these are only the wire shapes the room's state and events carry.

/** Someone in the room's call: their SFU session and the names of the tracks they publish ("mic", "cam", "screen"). */
@Serializable
data class CallPeer(
    val email: String,
    val session: String,
    val tracks: List<String> = emptyList(),
    /** Their microphone is off. */
    val muted: Boolean? = null,
)

/** A DM's call ringing the other person ([to]) until [until] (ms). */
@Serializable
data class CallRing(val from: String, val to: String, val until: Double)

/** A DM's call is recorded only when both people said yes; one no: not this call. */
@Serializable
data class CallConsent(val yes: List<String> = emptyList(), val no: List<String> = emptyList())

/** The room's call recorder (shared/call.ts): one more peer in the call, never a person. */
fun isCallRecorder(email: String): Boolean = email.endsWith("@call-recorder.invalid")
