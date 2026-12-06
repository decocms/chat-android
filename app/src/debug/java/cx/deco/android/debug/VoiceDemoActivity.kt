package cx.deco.android.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import cx.deco.android.designsystem.DecoTheme
import cx.deco.android.features.call.AudioKind
import cx.deco.android.features.voice.VoiceActions
import cx.deco.android.features.voice.VoiceContent
import cx.deco.android.features.voice.VoiceDest
import cx.deco.android.features.voice.VoiceGate
import cx.deco.android.features.voice.VoiceGateDialog
import cx.deco.android.features.voice.VoiceLanguage
import cx.deco.android.features.voice.VoiceLine
import cx.deco.android.features.voice.VoicePermission
import cx.deco.android.features.voice.VoicePhase
import cx.deco.android.features.voice.VoicePick
import cx.deco.android.features.voice.VoiceReply
import cx.deco.android.features.voice.VoiceSettings
import cx.deco.android.features.voice.VoiceState
import cx.deco.android.features.voice.greeting

/**
 * Debug builds only: the voice screen (features/voice) drawn in one state, for screenshots without an account or a
 * microphone. `adb shell am start -n cx.deco.android/.debug.VoiceDemoActivity --es state <name> [--es menu <menu>]`,
 * state = permission | listening | ending | muted | confirming | working | speaking | novoice | gate; menu = pick | audio | attach | settings.
 * Nothing here talks to a server.
 */
class VoiceDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val name = intent.getStringExtra("state") ?: "listening"
        val menu = intent.getStringExtra("menu")
        val thread = VoiceDest("demo", "e1", "Android · Modo voz")
        val routed = VoiceDest("demo", "main", "Android · Push", routed = true)
        val reply = VoiceReply(
            "Pronto: a tela de voz está no PR, com os testes da máquina de estados passando.",
            "Pronto: a tela de voz está no PR, com os testes da máquina de estados passando. " + "Detalhes do que mudou. ".repeat(10),
        )
        val state = when (name) {
            "muted" -> VoiceState(dest = thread, context = thread, muted = true)
            "confirming" -> VoiceState(phase = VoicePhase.Confirming("o push do Android parou de tocar no carro", routed, counting = true))
            "working" -> VoiceState(dest = thread, context = thread, waiting = true, started = true)
            "ending" -> VoiceState(dest = thread, context = thread, phase = VoicePhase.Listening(heard = "roda os testes do modo voz e abre o PR", ending = true))
            "speaking", "novoice" -> VoiceState(dest = thread, context = thread, last = reply, phase = VoicePhase.Speaking(VoiceLine.Reply(reply.summary, full = false, offer = true)))
            else -> VoiceState(dest = thread, context = thread, phase = VoicePhase.Listening(heard = "roda os testes do modo voz e abre o PR"))
        }
        val saying = if (name == "speaking" || name == "novoice") reply.summary + " Quer ouvir tudo?" else ""
        val picks = listOf(
            VoicePick(VoicePick.Kind.Agent, "claude", "Android · Modo voz", thread.copy(agent = "claude")),
            VoicePick(VoicePick.Kind.Thread, "Push no carro", "Android", VoiceDest("demo", "e2", "Android · Push no carro")),
            VoicePick(VoicePick.Kind.Room, "chat-ux", null, VoiceDest("ux", "main", "chat-ux")),
        )
        val actions = VoiceActions({}, {}, {}, {}, {}, {}, {}, {})
        setContent {
            DecoTheme(dark = true) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (name == "permission") {
                        VoicePermission(refused = false, onAllow = {}, onSettings = {}, onClose = {})
                    } else if (name == "gate") {
                        VoiceGateDialog(VoiceGate.NotListening, onAgents = {}, onAnyway = {}, onDismiss = {})
                    } else {
                        VoiceContent(
                            state = state,
                            level = if (name == "listening") 0.6f else 0f,
                            saying = saying,
                            greeting = greeting("Dex"),
                            files = if (name == "listening") listOf("tela.png") else emptyList(),
                            output = AudioKind.Speaker,
                            outputs = listOf(AudioKind.Speaker, AudioKind.Earpiece, AudioKind.Bluetooth),
                            picks = picks,
                            settings = VoiceSettings(),
                            on = actions,
                            menu = menu,
                            missingVoice = if (name == "novoice") VoiceLanguage.PtBr else null,
                        )
                    }
                }
            }
        }
    }
}
