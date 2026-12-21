package cx.deco.android.features.call

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A kind of audio device, as the call's menu lists it (call.devices). Stable across calls: the choice is saved by kind. */
enum class AudioKind { System, Speaker, Earpiece, Wired, Bluetooth, Usb, Builtin }

/** The pure rules of the call's audio route. JVM-tested. */
object AudioRoute {
    /** Where the call's sound goes when nothing is chosen: a headset when one is on, else the loudspeaker (a video call). */
    fun defaultOutput(available: Collection<AudioKind>): AudioKind = listOf(AudioKind.Bluetooth, AudioKind.Wired, AudioKind.Usb, AudioKind.Speaker)
        .firstOrNull { it in available } ?: available.firstOrNull() ?: AudioKind.Speaker

    /** The chosen output if it is there, else the default (a headset unplugged: back to the default). */
    fun output(chosen: AudioKind?, available: Collection<AudioKind>): AudioKind =
        chosen?.takeIf { it in available && it != AudioKind.System } ?: defaultOutput(available)

    /** The chosen microphone if it is there, else the system's. */
    fun input(chosen: AudioKind?, available: Collection<AudioKind>): AudioKind =
        chosen?.takeIf { it in available } ?: AudioKind.System

    fun outputKind(type: Int): AudioKind? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioKind.Speaker
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioKind.Earpiece
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> AudioKind.Wired
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, TYPE_BLE_HEADSET -> AudioKind.Bluetooth
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> AudioKind.Usb
        else -> null
    }

    fun inputKind(type: Int): AudioKind? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> AudioKind.Builtin
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> AudioKind.Wired
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, TYPE_BLE_HEADSET -> AudioKind.Bluetooth
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> AudioKind.Usb
        else -> null
    }

    /** AudioDeviceInfo.TYPE_BLE_HEADSET (API 31). */
    private const val TYPE_BLE_HEADSET = 26
}

/**
 * The call's sound on this device (call.devices): the communication mode while in a call, the
 * output (loudspeaker, earpiece, a wired or Bluetooth headset) and the microphone. A chosen device
 * that goes away gives the default; one that comes back is used again. The choice stays on this
 * device ([CallPrefsStore]).
 */
class CallAudio(context: Context, private val store: CallPrefsStore) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    data class State(
        val outputs: List<AudioKind> = emptyList(),
        val output: AudioKind = AudioKind.Speaker,
        val inputs: List<AudioKind> = emptyList(),
        val input: AudioKind = AudioKind.System,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** The microphone the call should record from (null: the system's); [WebRtcMedia] takes it. */
    var onInput: (AudioDeviceInfo?) -> Unit = {}

    private var on = false
    private var modeBefore = AudioManager.MODE_NORMAL

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
    }

    fun start() {
        if (on) return
        on = true
        modeBefore = audio.mode
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        audio.registerAudioDeviceCallback(devices, main)
        refresh()
    }

    fun stop() {
        if (!on) return
        on = false
        audio.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audio.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = false
            @Suppress("DEPRECATION")
            audio.stopBluetoothSco()
        }
        audio.mode = modeBefore
    }

    fun chooseOutput(kind: AudioKind) {
        store.output = kind
        refresh()
    }

    fun chooseInput(kind: AudioKind) {
        store.input = kind
        refresh()
    }

    private fun outputDevices(): Map<AudioKind, AudioDeviceInfo> {
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audio.availableCommunicationDevices
        else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        return list.mapNotNull { d -> AudioRoute.outputKind(d.type)?.let { it to d } }.toMap()
    }

    private fun inputDevices(): Map<AudioKind, AudioDeviceInfo> =
        audio.getDevices(AudioManager.GET_DEVICES_INPUTS).mapNotNull { d -> AudioRoute.inputKind(d.type)?.let { it to d } }.toMap()

    private fun refresh() {
        val outputs = outputDevices()
        val inputs = inputDevices()
        val output = AudioRoute.output(store.output, outputs.keys)
        val input = AudioRoute.input(store.input, inputs.keys)
        _state.value = State(
            outputs = outputs.keys.sortedBy { it.ordinal },
            output = output,
            inputs = listOf(AudioKind.System) + inputs.keys.sortedBy { it.ordinal },
            input = input,
        )
        if (!on) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            outputs[output]?.let { audio.setCommunicationDevice(it) }
        } else {
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = output == AudioKind.Speaker
            @Suppress("DEPRECATION")
            if (output == AudioKind.Bluetooth) audio.startBluetoothSco() else audio.stopBluetoothSco()
        }
        onInput(if (input == AudioKind.System) null else inputs[input])
    }
}

/** The call's choices kept on this device (SharedPreferences "call"). */
class CallPrefsStore(context: Context) : CallPrefs {
    private val prefs = context.getSharedPreferences("call", Context.MODE_PRIVATE)

    override var noise: Boolean
        get() = prefs.getBoolean("noise", true)
        set(value) = prefs.edit().putBoolean("noise", value).apply()

    /** call.hold-music: "Desligar a música", on this device (web localStorage `call:hold-music`). */
    val holdMusic = object : HoldMusic.Storage {
        override var off: Boolean
            get() = prefs.getBoolean("hold_music_off", false)
            set(value) = prefs.edit().putBoolean("hold_music_off", value).apply()
    }

    override var frontCamera: Boolean
        get() = prefs.getBoolean("front", true)
        set(value) = prefs.edit().putBoolean("front", value).apply()

    override var blur: Blur
        get() = Blur.of(prefs.getString("blur", null))
        set(value) = prefs.edit().putString("blur", value.name).apply()

    /** My front camera drawn as in a mirror, for me only (the camera dialog). */
    var mirror: Boolean
        get() = prefs.getBoolean("mirror", true)
        set(value) = prefs.edit().putBoolean("mirror", value).apply()

    override var volumes: Map<String, Double>
        get() = prefs.getString("volumes", null)?.split('\n').orEmpty().mapNotNull { line ->
            val (email, v) = line.split('\t').takeIf { it.size == 2 } ?: return@mapNotNull null
            v.toDoubleOrNull()?.takeIf { it in 0.0..CallSession.MAX_VOLUME }?.let { email to it }
        }.toMap()
        set(value) = prefs.edit().putString("volumes", value.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()

    var output: AudioKind?
        get() = prefs.getString("output", null)?.let { k -> AudioKind.entries.firstOrNull { it.name == k } }
        set(value) = prefs.edit().putString("output", value?.name).apply()

    var input: AudioKind?
        get() = prefs.getString("input", null)?.let { k -> AudioKind.entries.firstOrNull { it.name == k } }
        set(value) = prefs.edit().putString("input", value?.name).apply()
}
