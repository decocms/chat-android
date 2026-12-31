package cx.deco.android.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cx.deco.android.core.chat.AppRelease
import cx.deco.android.features.account.WhatsNewSheet
import kotlinx.coroutines.delay
import java.io.IOException

/**
 * home.update-notes, `--es whatsNew few|many|none|failed|loading`: the real "O que há de novo" sheet over made-up notes (few:
 * three items with sentences and one only for a computer, which the sheet leaves out; many: seven, the list scrolls; none: no notes; failed: the first read fails, "Tentar de novo" loads few; loading: never answers). No server.
 */
@Composable
fun WhatsNewGallery(mode: String) {
    val items = listOf(
        "Links de sala abrem no app" to "Clicou num link de sala no navegador? Ele abre direto no deco.chat do computador.",
        "Conectar um app já abre o login" to "Ao adicionar um app na sala, a tela de login dele aparece na hora.",
        "App que não carregou tem Tentar de novo" to "Se um app da sala não carregar, um botão tenta de novo sem recarregar a página.",
        "Sala privada não gera link público" to "Em sala privada, o link de um app fica só pra quem está na sala.",
        "Salas grandes sem travar" to "Salas com milhares de mensagens rolam lisas, no computador e no celular.",
        "Voltar e Avançar no topo da sala" to "Dois botões levam pra sala ou thread de antes.",
        "Menos bateria" to "Numa sala grande, o app gasta menos bateria.",
        "Busca acha arquivos" to "A busca agora encontra também os arquivos da sala.",
    ).let { if (mode == "many") it else it.take(4) }
    val release = AppRelease(
        "1.11.222",
        if (mode == "none") emptyList() else listOf(AppRelease.Note("1.11.222", pt = items.map { it.first }, ptDesc = items.map { it.second }, phone = items.indices.map { it > 0 })),
    )
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        var reads by remember { mutableIntStateOf(0) }
        WhatsNewSheet(onDismiss = {}, load = {
            if (mode == "failed" && reads++ == 0) throw IOException("sample")
            if (mode == "loading") delay(Long.MAX_VALUE)
            release
        })
    }
}
