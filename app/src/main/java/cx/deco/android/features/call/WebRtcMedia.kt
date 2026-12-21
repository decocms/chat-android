package cx.deco.android.features.call

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjection
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.MediaConstraints
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpParameters
import org.webrtc.RtpTransceiver
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.AudioProcessingOptions
import org.webrtc.audio.JavaAudioDeviceModule
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt

/** A camera or a screen as org.webrtc has it; [mirror]: drawn as in a mirror (my front camera). */
class WebRtcVideo(val track: VideoTrack, val mirror: Boolean = false) : CallVideo

/**
 * The call's peer connection and media on org.webrtc (io.github.webrtc-sdk:android). One instance
 * per call: [openMic] builds the factory, [close] lets everything go. The numbers are the web's
 * (session.ts): the voice at 32 kbps, the camera captured at 720p and sent at half (360p, 24 fps,
 * 500 kbps), the screen at most 1080p and 30 fps at 2.5 Mbps keeping its sharpness.
 */
class WebRtcMedia(private val context: Context) : CallMedia {
    private var factory: PeerConnectionFactory? = null
    private var adm: JavaAudioDeviceModule? = null
    private var pc: PeerConnection? = null
    private var micSource: AudioSource? = null
    private var mic: AudioTrack? = null
    private var camera: Capture? = null
    private var screen: Capture? = null
    private val senders = mutableMapOf<String, RtpTransceiver>()
    private val voices = mutableMapOf<String, AudioTrack>()
    private val volumes = mutableMapOf<String, Double>()
    @Volatile private var micLevel = 0.0

    private var blur = Blur.None

    private class Capture(
        val capturer: VideoCapturer,
        val helper: SurfaceTextureHelper,
        val source: VideoSource,
        val track: VideoTrack,
        val processor: BlurProcessor? = null,
    )

    override fun openMic(noise: Boolean): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        return runCatching {
            init(context)
            val adm = JavaAudioDeviceModule.builder(context)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(noise)
                .setSamplesReadyCallback { samples ->
                    micLevel = rms(samples.data)
                    echo(samples)
                }
                .createAudioDeviceModule()
            this.adm = adm
            val egl = egl.eglBaseContext
            val factory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl))
                .createPeerConnectionFactory()
            this.factory = factory
            val source = factory.createAudioSource(micConstraints(noise))
            micSource = source
            mic = factory.createAudioTrack("mic", source).also { applyNoise(it, noise) }
            true
        }.getOrElse {
            close()
            false
        }
    }

    override fun connect(events: CallMedia.Events) {
        val factory = factory ?: return
        val config = PeerConnection.RTCConfiguration(listOf(PeerConnection.IceServer.builder(STUN).createIceServer())).apply {
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        pc = factory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onTrack(transceiver: RtpTransceiver) {
                val mid = transceiver.mid ?: return
                when (val track = transceiver.receiver.track()) {
                    is VideoTrack -> events.onTrack(mid, WebRtcVideo(track))
                    is AudioTrack -> {
                        synchronized(voices) { voices[mid] = track }
                        track.setVolume(volumes[mid] ?: 1.0)
                        events.onTrack(mid, null)
                    }
                    else -> Unit
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                if (newState == PeerConnection.PeerConnectionState.FAILED) events.onFailed()
            }

            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidate(candidate: org.webrtc.IceCandidate) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out org.webrtc.IceCandidate>) = Unit
            override fun onAddStream(stream: org.webrtc.MediaStream) = Unit
            override fun onRemoveStream(stream: org.webrtc.MediaStream) = Unit
            override fun onDataChannel(channel: org.webrtc.DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
        })
    }

    override fun addSender(name: String): Boolean {
        val pc = pc ?: return false
        val track: MediaStreamTrack = when (name) {
            CallPlan.MIC -> mic
            CallPlan.CAM -> camera?.track
            CallPlan.SCREEN -> screen?.track
            else -> null
        } ?: return false
        val init = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, listOf("deco"))
        senders[name] = pc.addTransceiver(track, init) ?: return false
        return true
    }

    override suspend fun offer(): String {
        val pc = pc ?: error("no connection")
        val sdp = pc.sdp { o -> createOffer(o, MediaConstraints()) }
        pc.set { o -> setLocalDescription(o, sdp) }
        // ICE gathers in the background; the SFU takes the candidates the offer has (STUN, a few ms).
        return pc.localDescription?.description ?: sdp.description
    }

    override suspend fun answer(): String {
        val pc = pc ?: error("no connection")
        val sdp = pc.sdp { o -> createAnswer(o, MediaConstraints()) }
        pc.set { o -> setLocalDescription(o, sdp) }
        return pc.localDescription?.description ?: sdp.description
    }

    override suspend fun setRemote(type: String, sdp: String) {
        val pc = pc ?: error("no connection")
        pc.set { o -> setRemoteDescription(o, SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdp)) }
    }

    override suspend fun rollback() {
        val pc = pc ?: return
        runCatching { pc.set { o -> setLocalDescription(o, SessionDescription(SessionDescription.Type.ROLLBACK, "")) } }
    }

    override fun mid(name: String): String = senders[name]?.mid.orEmpty()

    override fun limit(name: String) {
        val sender = senders[name]?.sender ?: return
        runCatching {
            val params = sender.parameters
            val encoding = params.encodings.firstOrNull() ?: return
            when (name) {
                CallPlan.MIC -> encoding.maxBitrateBps = MIC_MAX_BPS
                CallPlan.CAM -> {
                    encoding.maxBitrateBps = CAM_MAX_BPS
                    encoding.scaleResolutionDownBy = 2.0
                    encoding.maxFramerate = 24
                }
                CallPlan.SCREEN -> encoding.maxBitrateBps = SCREEN_MAX_BPS
            }
            // With little bandwidth, a screen keeps its sharpness (text) and a camera its motion.
            params.degradationPreference = if (name == CallPlan.SCREEN) RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION else RtpParameters.DegradationPreference.BALANCED
            sender.setParameters(params)
        }
    }

    override fun removeSender(name: String) {
        senders.remove(name)?.let { runCatching { it.sender.setTrack(null, false) } }
    }

    override fun setMicEnabled(on: Boolean) {
        mic?.setEnabled(on)
        micOn = on
    }

    // call.mic-test: "Ouvir meu microfone" plays what the microphone records (after the device's cleanups) to me.
    @Volatile private var hearing = false
    @Volatile private var micOn = true
    private var player: android.media.AudioTrack? = null

    override fun hearMe(on: Boolean) {
        hearing = on
        if (!on) stopEcho()
    }

    private fun echo(samples: JavaAudioDeviceModule.AudioSamples) {
        if (!hearing) return
        // Muted: the call sends silence, so the test plays nothing (web: the disabled track).
        if (!micOn) return
        val track = player ?: runCatching {
            val channel = if (samples.channelCount == 2) android.media.AudioFormat.CHANNEL_OUT_STEREO else android.media.AudioFormat.CHANNEL_OUT_MONO
            val size = android.media.AudioTrack.getMinBufferSize(samples.sampleRate, channel, samples.audioFormat)
            android.media.AudioTrack.Builder()
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                .setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(samples.sampleRate).setChannelMask(channel).setEncoding(samples.audioFormat).build())
                .setBufferSizeInBytes(maxOf(size, samples.data.size * 4))
                .setTransferMode(android.media.AudioTrack.MODE_STREAM)
                .build().also { it.play() }
        }.getOrNull()?.also { player = it } ?: return
        // Never block the recording thread: a chunk that does not fit is dropped.
        runCatching { track.write(samples.data, 0, samples.data.size, android.media.AudioTrack.WRITE_NON_BLOCKING) }
    }

    private fun stopEcho() {
        val track = player ?: return
        player = null
        runCatching { track.stop() }
        runCatching { track.release() }
    }

    /** The microphone to record from (call.devices); null = the system's. */
    fun setInput(device: android.media.AudioDeviceInfo?) {
        runCatching { adm?.setPreferredInputDevice(device) }
    }

    override fun setNoise(on: Boolean) {
        adm?.setNoiseSuppressorEnabled(on)
        mic?.let { applyNoise(it, on) }
    }

    override fun startCamera(front: Boolean): CallVideo? {
        val factory = factory ?: return null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return null
        stopCamera()
        return runCatching {
            val enumerator = Camera2Enumerator(context)
            val name = cameraName(enumerator, front) ?: return null
            val capturer = enumerator.createCapturer(name, null)
            val helper = SurfaceTextureHelper.create("deco-cam", egl.eglBaseContext)
            val source = factory.createVideoSource(false)
            val processor = BlurProcessor().also { it.blur = blur }
            source.setVideoProcessor(processor)
            capturer.initialize(helper, context, source.capturerObserver)
            capturer.startCapture(1280, 720, 30)
            val track = factory.createVideoTrack("cam", source)
            camera = Capture(capturer, helper, source, track, processor)
            WebRtcVideo(track, mirror = enumerator.isFrontFacing(name))
        }.getOrNull()
    }

    override fun switchCamera(front: Boolean) {
        val capturer = camera?.capturer as? CameraVideoCapturer ?: return
        val name = cameraName(Camera2Enumerator(context), front) ?: return
        capturer.switchCamera(null, name)
    }

    override fun setBlur(blur: Blur) {
        this.blur = blur
        camera?.processor?.blur = blur
    }

    override fun stopCamera() {
        camera?.let(::release)
        camera = null
    }

    override fun startScreen(permission: Any, onStopped: () -> Unit): CallVideo? {
        val factory = factory ?: return null
        val data = permission as? Intent ?: return null
        stopScreen()
        return runCatching {
            val capturer = ScreenCapturerAndroid(data, object : MediaProjection.Callback() {
                override fun onStop() = onStopped()
            })
            val helper = SurfaceTextureHelper.create("deco-screen", egl.eglBaseContext)
            val source = factory.createVideoSource(true)
            capturer.initialize(helper, context, source.capturerObserver)
            val metrics = context.resources.displayMetrics
            val (w, h) = screenSize(metrics.widthPixels, metrics.heightPixels)
            capturer.startCapture(w, h, 30)
            val track = factory.createVideoTrack("screen", source)
            screen = Capture(capturer, helper, source, track)
            WebRtcVideo(track)
        }.getOrNull()
    }

    override fun stopScreen() {
        screen?.let(::release)
        screen = null
    }

    override fun setRemoteVolume(mid: String, volume: Double) {
        volumes[mid] = volume
        synchronized(voices) { voices[mid] }?.setVolume(volume)
    }

    override suspend fun stats(): CallMedia.Stats {
        val pc = pc ?: return CallMedia.Stats(mine = micLevel)
        val report = suspendCancellableCoroutine { cont -> pc.getStats { cont.resume(it) } }
        var received = 0L
        val sent = mutableMapOf<String, Long>()
        val levels = mutableMapOf<String, Double>()
        for (stat in report.statsMap.values) {
            val m = stat.members
            when (stat.type) {
                "inbound-rtp" -> {
                    received += number(m["bytesReceived"]).toLong()
                    val mid = m["mid"] as? String
                    if (mid != null && m["kind"] == "audio") levels[mid] = number(m["audioLevel"])
                }
                "outbound-rtp" -> (m["mid"] as? String)?.let { sent[it] = number(m["bytesSent"]).toLong() }
            }
        }
        return CallMedia.Stats(received = received, sent = sent, levels = levels, mine = micLevel)
    }

    override fun close() {
        senders.clear()
        synchronized(voices) { voices.clear() }
        runCatching { pc?.dispose() }
        pc = null
        stopCamera()
        stopScreen()
        runCatching { mic?.dispose() }
        runCatching { micSource?.dispose() }
        mic = null
        micSource = null
        runCatching { factory?.dispose() }
        factory = null
        runCatching { adm?.release() }
        adm = null
        micLevel = 0.0
        hearing = false
        micOn = true
        stopEcho()
    }

    private fun release(capture: Capture) {
        runCatching { capture.capturer.stopCapture() }
        runCatching { capture.capturer.dispose() }
        runCatching { capture.track.dispose() }
        runCatching { capture.source.dispose() }
        runCatching { capture.helper.dispose() }
        capture.processor?.release()
    }

    private fun applyNoise(track: AudioTrack, noise: Boolean) {
        runCatching { track.setAudioProcessingOptions(AudioProcessingOptions(true, noise, true, true)) }
    }

    private suspend fun PeerConnection.sdp(call: PeerConnection.(SdpObserver) -> Unit): SessionDescription =
        suspendCancellableCoroutine { cont ->
            call(object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription) = cont.resume(sdp)
                override fun onCreateFailure(error: String?) = cont.resumeWithException(IllegalStateException(error ?: "sdp"))
                override fun onSetSuccess() = Unit
                override fun onSetFailure(error: String?) = Unit
            })
        }

    private suspend fun PeerConnection.set(call: PeerConnection.(SdpObserver) -> Unit): Unit =
        suspendCancellableCoroutine { cont ->
            call(object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription) = Unit
                override fun onCreateFailure(error: String?) = Unit
                override fun onSetSuccess() = cont.resume(Unit)
                override fun onSetFailure(error: String?) = cont.resumeWithException(IllegalStateException(error ?: "set"))
            })
        }

    companion object {
        private const val STUN = "stun:stun.cloudflare.com:3478"
        private const val MIC_MAX_BPS = 32_000
        private const val CAM_MAX_BPS = 500_000
        private const val SCREEN_MAX_BPS = 2_500_000

        /** One GL context for every picture of the app (renderers and encoders share it). */
        val egl: EglBase by lazy { EglBase.create() }

        @Volatile private var initialized = false

        fun init(context: Context) {
            if (initialized) return
            synchronized(this) {
                if (initialized) return
                PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
                initialized = true
            }
        }

        private fun micConstraints(noise: Boolean) = MediaConstraints().apply {
            mandatory += MediaConstraints.KeyValuePair("googEchoCancellation", "true")
            mandatory += MediaConstraints.KeyValuePair("googAutoGainControl", "true")
            mandatory += MediaConstraints.KeyValuePair("googHighpassFilter", "true")
            mandatory += MediaConstraints.KeyValuePair("googNoiseSuppression", noise.toString())
        }

        private fun cameraName(enumerator: Camera2Enumerator, front: Boolean): String? =
            enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) == front } ?: enumerator.deviceNames.firstOrNull()

        /** The screen at most 1080p on its short side, its shape kept. */
        fun screenSize(width: Int, height: Int, max: Int = 1080): Pair<Int, Int> {
            val short = minOf(width, height)
            if (short <= max) return width to height
            val scale = max.toDouble() / short
            return ((width * scale).toInt() / 2 * 2) to ((height * scale).toInt() / 2 * 2)
        }

        /** The level (0 to 1) of 16-bit PCM samples. */
        fun rms(data: ByteArray): Double {
            if (data.size < 2) return 0.0
            val shorts = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            var sum = 0.0
            val n = shorts.remaining()
            for (i in 0 until n) {
                val s = shorts.get(i) / 32768.0
                sum += s * s
            }
            return sqrt(sum / n)
        }

        private fun number(value: Any?): Double = when (value) {
            is Number -> value.toDouble()
            is BigInteger -> value.toDouble()
            else -> 0.0
        }
    }
}
