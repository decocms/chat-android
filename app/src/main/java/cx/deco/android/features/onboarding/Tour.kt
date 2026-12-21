package cx.deco.android.features.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import cx.deco.android.designsystem.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import cx.deco.android.designsystem.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import cx.deco.android.R
import cx.deco.android.designsystem.DecoColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * onboarding.tour (decocms/chat web/features/onboarding/tour.ts, model.ts TOUR_STOPS, Tour.svelte): the screen dims,
 * the area of each stop stays lit with a lime ring, and a card beside it says what the area is ("1 de 8", Pular tour,
 * Voltar, Próximo / Concluir). A stop whose area is not on screen is passed. Back (Esc) skips it; ← and → (or Enter)
 * move. "Ver o tour" in the guide's menu starts it.
 */
object Tour {
    data class Stop(val id: String, val title: Pair<String, String>, val body: Pair<String, String>)

    /** The app's areas, in order: the inbox, the rooms, the room's topics, the composer, the doc, Nova sala, Buscar, the guide. */
    val STOPS = listOf(
        Stop("inbox", "Caixa de entrada" to "Inbox",
            "Menções, pedidos e respostas dos agents, de todas as salas, chegam aqui." to "Mentions, requests and agent replies from every room land here."),
        Stop("rooms", "Suas salas" to "Your rooms",
            "Cada quadrado é uma sala. Clique com o botão direito pra editar, mover pra uma pasta ou arquivar." to
                "Each tile is a room. Right-click to edit it, move it to a folder or archive it."),
        Stop("topics", "Tópicos" to "Topics",
            "Cada assunto da sala vira um tópico, com dono e status." to "Each subject in the room becomes a topic, with an owner and a status."),
        Stop("composer", "Escreva aqui" to "Write here",
            "Sua mensagem vai pra sala toda. Com @, você chama uma pessoa ou um agent." to "Your message goes to the whole room. Use @ to call a person or an agent."),
        Stop("doc", "O doc da sala" to "The room's doc",
            "O que a sala decidiu fica escrito aqui. Pessoas e agents editam o mesmo doc." to
                "What the room decided is written down here. People and agents edit the same doc."),
        Stop("new", "Nova sala" to "New room",
            "Um projeto novo começa aqui. Quem você citar recebe o convite." to "Start a new project here. Anyone you name gets an invite."),
        Stop("search", "Buscar" to "Search",
            "Procure salas, mensagens e pessoas. Atalho: {key}K." to "Search rooms, messages and people. Shortcut: {key}K."),
        Stop("guide", "Guia e tour" to "Guide and tour",
            "Aqui ficam o guia do deco.chat e este tour, se quiser ver de novo." to
                "The deco.chat guide lives here, and so does this tour if you want it again."),
    )

    /** The tour's next stop from [at] (`on[i]`: stop i is on screen); null = the tour ends. */
    fun next(at: Int, on: List<Boolean>): Int? = (at + 1 until on.size).firstOrNull { on[it] }

    /** The stop before [at] that is on screen; the first stop stays. */
    fun back(at: Int, on: List<Boolean>): Int = (at - 1 downTo 0).firstOrNull { on[it] } ?: at

    /** The card beside the area, kept on the screen: above a wide area, else on the side with more room. */
    fun placeCard(hole: Rect, card: Size, screen: Size, gap: Float = 12f, margin: Float = 12f): Offset {
        fun clamp(v: Float, min: Float, max: Float) = maxOf(min, minOf(v, maxOf(min, max)))
        val wide = hole.width > screen.width * 0.4f
        val x: Float
        val y: Float
        if (wide) {
            x = hole.left
            y = if (hole.top - gap - card.height >= margin) hole.top - gap - card.height else hole.bottom + gap
        } else {
            x = if (hole.left + hole.width / 2 > screen.width / 2) hole.left - gap - card.width else hole.right + gap
            y = hole.top
        }
        return Offset(clamp(x, margin, screen.width - margin - card.width), clamp(y, margin, screen.height - margin - card.height))
    }

    /** The stop on screen (an index of [STOPS]), or null when it is not running. */
    private val _stop = MutableStateFlow<Int?>(null)
    val stop: StateFlow<Int?> = _stop.asStateFlow()

    fun start() { _stop.value = 0 }
    fun go(stop: Int) = _stop.update { if (it == null) it else stop }
    fun stop() { _stop.value = null }

    /** Where each stop's areas are now, in root pixels (each [tourTarget] on screen, by its own key). */
    internal val areas = mutableStateMapOf<Any, Pair<String, Rect>>()

    /** A stop's area: the union of its targets on screen (the room tiles), null when none is drawn. */
    fun area(index: Int): Rect? {
        val id = STOPS.getOrNull(index)?.id ?: return null
        return areas.values.filter { it.first == id && it.second.width > 0 && it.second.height > 0 }.map { it.second }
            .reduceOrNull { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
    }

    fun onScreen(): List<Boolean> = STOPS.indices.map { area(it) != null }
}

/** Marks this element as the area of the tour's stop [id] (web `data-tour="…"`), while it is drawn. */
fun Modifier.tourTarget(id: String): Modifier = composed {
    val key = remember { Any() }
    DisposableEffect(key) { onDispose { Tour.areas.remove(key) } }
    onGloballyPositioned { Tour.areas[key] = id to it.boundsInRoot() }
}

/** The tour over the whole app (web Tour.svelte); AppShell's place is MainActivity. */
@Composable
fun TourOverlay() {
    val at = Tour.stop.collectAsStateWithLifecycle().value ?: return
    val lang = stringResource(R.string.agents_stage_lang)
    val en = lang == "en"
    val hole = Tour.area(at)
    val on = Tour.onScreen()
    // A stop whose area stays away for a moment is passed (web: 45 frames).
    LaunchedEffect(at, hole == null) {
        if (hole != null) return@LaunchedEffect
        delay(750)
        if (Tour.area(at) == null) Tour.next(at, Tour.onScreen())?.let(Tour::go) ?: Tour.stop()
    }
    fun move(action: String) {
        val now = Tour.onScreen()
        when (action) {
            "continue" -> Tour.next(at, now)?.let(Tour::go) ?: Tour.stop()
            "back" -> Tour.go(Tour.back(at, now))
            else -> Tour.stop()
        }
    }
    BackHandler { move("skip") }
    val shown = on.indices.filter { on[it] }
    val position = maxOf(0, shown.indexOf(at))
    val last = position + 1 >= shown.size
    val stop = Tour.STOPS[at]
    val focus = remember { FocusRequester() }
    LaunchedEffect(at) { runCatching { focus.requestFocus() } }
    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier.fillMaxSize().testTag("tour.overlay")
            // Everything under the dim waits: one layer over the page eats the taps.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.Escape -> { move("skip"); true }
                    Key.DirectionRight, Key.Enter -> { move("continue"); true }
                    Key.DirectionLeft -> { move("back"); true }
                    else -> false
                }
            },
    ) {
        val screen = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
        // 6 dp around the area, kept 2 dp inside the screen.
        val lit = hole?.let {
            val pad = with(density) { 6.dp.toPx() }
            val edge = with(density) { 2.dp.toPx() }
            Rect(maxOf(edge, it.left - pad), maxOf(edge, it.top - pad), minOf(screen.width - edge, it.right + pad), minOf(screen.height - edge, it.bottom + pad))
        }
        val lime = DecoColors.brandLime
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Color.Black.copy(alpha = 0.55f))
            if (lit != null) {
                val r = CornerRadius(12.dp.toPx())
                drawRoundRect(Color.Transparent, lit.topLeft, lit.size, r, blendMode = BlendMode.Clear)
                drawRoundRect(lime, lit.topLeft, lit.size, r, style = Stroke(2.dp.toPx()))
            }
        }
        if (lit != null) {
            var card by remember { mutableStateOf(IntSize.Zero) }
            val place = Tour.placeCard(lit, Size(card.width.toFloat(), card.height.toFloat()), screen)
            Surface(
                Modifier.offset { IntOffset(place.x.toInt(), place.y.toInt()) }.widthIn(max = 320.dp).onSizeChanged { card = it }
                    .testTag("tour.card.${stop.id}"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp,
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (en) "{n} of {total}" else "{n} de {total}").replace("{n}", "${position + 1}").replace("{total}", "${shown.size}"),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("tour.count"),
                        )
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            shown.forEachIndexed { i, _ ->
                                Box(Modifier.size(6.dp).clip(CircleShape).background(if (i <= position) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline))
                            }
                        }
                    }
                    Text(if (en) stop.title.second else stop.title.first, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    Text(
                        (if (en) stop.body.second else stop.body.first).replace("{key}", "Ctrl+"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!last) TextButton(onClick = { move("skip") }, modifier = Modifier.testTag("tour.skip")) { Text(if (en) "Skip tour" else "Pular tour") }
                        if (position > 0) TextButton(onClick = { move("back") }, modifier = Modifier.testTag("tour.back")) { Text(if (en) "Back" else "Voltar") }
                        Button(onClick = { move("continue") }, modifier = Modifier.testTag("tour.next")) {
                            Text(if (last) (if (en) "Complete" else "Concluir") else (if (en) "Next" else "Próximo"))
                        }
                    }
                }
            }
        }
    }
}
