package cx.deco.android.features.call

/**
 * A picture to draw on the stage: a camera or a screen, mine or someone's. The WebRTC side
 * ([WebRtcMedia]) hands its own; [VideoView] draws it.
 */
interface CallVideo

/**
 * The one peer connection of a call and the device's media, as [CallSession] needs them.
 * [WebRtcMedia] is the real one (org.webrtc); the tests hand a fake, so the negotiation with
 * the SFU runs on the JVM. Senders are keyed by their track's name: "mic", "cam", "screen".
 */
interface CallMedia {
    interface Events {
        /** A track another person publishes arrived on transceiver [mid]. */
        fun onTrack(mid: String, video: CallVideo?)
        /** The connection to the SFU failed for good. */
        fun onFailed()
    }

    /** What the connection counted: for the month's budget, the idle screen and who is speaking. */
    data class Stats(
        /** Bytes received on every track since the call started. */
        val received: Long = 0,
        /** Bytes sent by transceiver mid. */
        val sent: Map<String, Long> = emptyMap(),
        /** The audio level (0 to 1) of each received voice, by mid. */
        val levels: Map<String, Double> = emptyMap(),
        /** My microphone's level (0 to 1). */
        val mine: Double = 0.0,
    )

    /** Opens the microphone with the noise suppression [noise] on or off. false: it did not open. */
    fun openMic(noise: Boolean): Boolean

    /** A new peer connection to the SFU (STUN only, max-bundle). */
    fun connect(events: Events)

    /** A sendonly transceiver for the local track [name] (the mic, or a camera/screen already started). */
    fun addSender(name: String): Boolean

    /** createOffer + setLocalDescription; the local SDP. */
    suspend fun offer(): String

    /** createAnswer + setLocalDescription; the local SDP. */
    suspend fun answer(): String

    suspend fun setRemote(type: String, sdp: String)

    /** Undoes an offer the SFU did not take. */
    suspend fun rollback()

    /** The sender's transceiver mid, once negotiated ("" before). */
    fun mid(name: String): String

    /** The ceiling of what a track sends (session.ts push). */
    fun limit(name: String)

    /** The sender stops sending (its track is let go). */
    fun removeSender(name: String)

    /** Mute: the track is disabled (silence, and silence is not sent); the sender keeps it. */
    fun setMicEnabled(on: Boolean)

    /** The noise suppression on or off, in the call now. */
    fun setNoise(on: Boolean)

    /** My camera, [front] or back: its picture for my own view. null: it did not open. */
    fun startCamera(front: Boolean): CallVideo?
    fun switchCamera(front: Boolean)
    fun stopCamera()

    /** How much my camera's background is blurred, now and for the camera started next. */
    fun setBlur(blur: Blur)

    /** My screen, from the system's permission ([permission] is its result Intent). */
    fun startScreen(permission: Any, onStopped: () -> Unit): CallVideo?
    fun stopScreen()

    /** How loud I hear the voice on [mid] (0 to 2; 0 = silenced for me). */
    fun setRemoteVolume(mid: String, volume: Double)

    suspend fun stats(): Stats

    /** call.mic-test (web session.ts toggleHearMe): my microphone as the call sends it, played to me, as a sound test. */
    fun hearMe(on: Boolean) {}

    /** Everything stops: the connection, the microphone, the camera, the screen. */
    fun close()
}
