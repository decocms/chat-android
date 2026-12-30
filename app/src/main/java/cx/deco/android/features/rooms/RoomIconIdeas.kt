package cx.deco.android.features.rooms

import cx.deco.android.core.chat.AgentsRoom
import cx.deco.android.core.chat.Book
import cx.deco.android.features.account.AgentLive
import cx.deco.android.core.ui.Tint
import java.text.Normalizer

/**
 * "Ícone da sala" (Pamela, mock 4, deco.chat room b1e9be13fb69, thread 13af137f): the ideas the app draws for a room by
 * itself (an emoji or the room's initials on one of the room colors), when the banner of a new room shows, and the
 * message that asks your own agent to draw three options. Word for word decocms/chat `web/features/rooms/iconIdeas.ts`
 * (#1759), so a room gets the same three ideas on the web, the desktop and here: RoomIconIdeasTest compares them with
 * what the web's function answers (`tools/room-icon-ideas/fixture.sh`). Pure: [RoomIconSheet] draws the tiles and
 * [IdeaPng] makes the PNG.
 */
object RoomIconIdeas {
    enum class Kind { Emoji, Initials }

    /** One idea: its emoji or initials on a room color. */
    data class Idea(val kind: Kind, val text: String, val tint: Tint)

    /** shared/schemas.ts TINTS, in its order: the colors of the ideas go round it. */
    private val TINTS = listOf(Tint.BLUE, Tint.GREEN, Tint.YELLOW, Tint.ORANGE, Tint.PINK, Tint.PURPLE)

    /** Words of a room's name (folded: no accents, lower case) and the emoji that each one suggests. */
    private val WORDS: List<Pair<List<String>, String>> = listOf(
        listOf("lancamento", "launch", "release", "estreia") to "🚀",
        listOf("design", "ui", "ux", "marca", "brand", "identidade") to "🎨",
        listOf("financeiro", "financas", "finance", "pagamento", "billing", "orcamento") to "💰",
        listOf("suporte", "support", "atendimento", "help", "ajuda", "sac") to "🛟",
        listOf("marketing", "campanha", "campaign", "growth", "midia") to "📣",
        listOf("produto", "produtos", "product", "roadmap") to "📦",
        listOf("vendas", "sales", "comercial", "deals", "crm") to "📈",
        listOf("loja", "store", "shop", "ecommerce", "site") to "🛍️",
        listOf("dev", "engenharia", "engineering", "codigo", "code", "api", "app") to "💻",
        listOf("dados", "data", "analytics", "metricas", "relatorio", "report") to "📊",
        listOf("casa", "home", "familia", "family") to "🏠",
        listOf("viagem", "trip", "travel", "ferias") to "✈️",
        listOf("musica", "music", "podcast") to "🎵",
        listOf("comida", "food", "receita", "recipe", "jantar") to "🍳",
        listOf("pessoas", "rh", "hr", "time", "team", "people", "contratacao") to "🤝",
        listOf("juridico", "legal", "contrato", "contratos") to "⚖️",
        listOf("evento", "eventos", "event", "festa", "party") to "🎉",
        listOf("escola", "estudo", "aula", "curso", "study", "school") to "📚",
        listOf("saude", "health", "treino") to "🩺",
        listOf("bug", "bugs", "incidente", "incident", "qa") to "🐞",
        listOf("ideias", "ideas", "brainstorm", "pesquisa", "research") to "💡",
        listOf("mobile", "ios", "android", "celular") to "📱",
        listOf("video", "videos", "filme", "youtube") to "🎬",
        listOf("foto", "fotos", "photo", "photos") to "📷",
    )

    /** Emoji for any room, after the ones its name suggests. */
    private val ANY = listOf("✨", "🌱", "🧭", "🎯", "🪐", "🌊", "🔥", "⭐", "🍀", "🧩", "🌈", "🦊")

    /** Small words that are not the room's subject: no initial and no emoji from them. */
    private val SMALL = setOf(
        "a", "o", "as", "os", "e", "de", "da", "do", "das", "dos", "em", "na", "no", "pra", "para", "com",
        "the", "of", "and", "for", "to", "in",
    )

    private val MARKS = Regex("[\u0300-\u036f]")
    private val WORD = Regex("[\\p{L}\\p{N}]+")

    /** iconIdeas.ts `fold`: no accents (NFD, the combining marks out), lower case. */
    internal fun fold(value: String): String = MARKS.replace(Normalizer.normalize(value, Normalizer.Form.NFD), "").lowercase()

    /** The words of a name, as written (letters and digits only), without the small ones. */
    private fun words(title: String): List<String> = WORD.findAll(title).map { it.value }.filter { fold(it) !in SMALL }.toList()

    /** iconIdeas.ts `hash`: FNV-1a over the code points, unsigned 32 bits (the order of the colors and other emoji). */
    internal fun hash(text: String): Long {
        var h = 2166136261L.toInt()
        text.codePoints().forEach { cp ->
            h = h xor cp
            h *= 16777619 // Math.imul: the low 32 bits
        }
        return h.toLong() and 0xFFFFFFFFL
    }

    /**
     * The room's initials: the first letters of its first two words ("Aurora Casa · lançamento" → "AC"), or the first
     * two letters of a name with one word ("Financeiro" → "Fi"); "#" with no word. As the web, the two-word case takes
     * each word's first UTF-16 unit (`first[0]`), the one-word case its first two code points.
     */
    fun initials(title: String): String {
        val list = words(title)
        val first = list.firstOrNull() ?: return "#"
        val second = list.getOrNull(1)
        if (second != null) return ("" + first[0] + second[0]).uppercase()
        val letters = first.codePoints().toArray().map { String(Character.toChars(it)) }
        return letters[0].uppercase() + (letters.getOrNull(1) ?: "").lowercase()
    }

    /** The emoji for a room: the ones its name suggests first, then the others in an order its name decides. */
    fun emojis(title: String): List<String> {
        val folded = words(title).map(::fold).toSet()
        val named = WORDS.filter { (keys, _) -> keys.any { it in folded } }.map { it.second }
        val start = (hash(fold(title)) % ANY.size).toInt()
        val rest = ANY.drop(start) + ANY.take(start)
        return LinkedHashSet(named + rest).toList()
    }

    /**
     * The three ideas of round [round] ("Gerar outras" adds one): an emoji, the initials, another emoji. The initials of
     * round 0 are on the room's own color, when it has one. Each idea has another color.
     */
    fun ideas(title: String, tint: String?, round: Int = 0): List<Idea> {
        val emojis = emojis(title)
        val own = TINTS.indexOfFirst { it.id == tint }
        val base = if (own >= 0) own.toLong() else hash(fold(title)) % TINTS.size
        fun color(step: Int) = TINTS[((base + round * 3L + step) % TINTS.size).toInt()]
        fun emoji(at: Int) = emojis[at % emojis.size]
        return listOf(
            Idea(Kind.Emoji, emoji(round * 2), color(1)),
            Idea(Kind.Initials, initials(title), color(0)),
            Idea(Kind.Emoji, emoji(round * 2 + 1), color(2)),
        )
    }

    /** The banner "Dê uma cara pra esta sala" shows for this long after the room was made. */
    const val HINT_MS = 7L * 24 * 60 * 60 * 1000

    /**
     * The banner over a room's conversation (room-shell.icon-hint): only for who made the room, a room (not a DM or a
     * group) with no icon, in its first days, until its ✕ ([hidden]).
     */
    fun showsHint(room: Book?, me: String?, now: Long, hidden: Boolean): Boolean {
        if (room == null || me.isNullOrEmpty() || hidden) return false
        if (room.owner != me || room.dm || room.group || (room.icon != null && room.icon != 0.0)) return false
        val age = now - room.createdAt
        return room.createdAt > 0 && age >= 0 && age < HINT_MS
    }

    /**
     * The tag (`ana-claude`, no `@`) of your agent that gets the request: one switched on here, a listening one first,
     * by the roster's handle (else its full form). Null when no agent of yours is on in the room.
     */
    fun requestAgentTag(room: AgentsRoom, me: String): String? {
        val row = room.callable.filter { it.email == me && it.on }.sortedByDescending { it.listening }.firstOrNull() ?: return null
        val listed = room.roster.firstOrNull { it.agentId == row.id && it.removed != true }
        return listed?.handle?.takeIf { it.isNotEmpty() } ?: AgentLive.fullName(row.name, AgentLive.ownerHandle(row.email, null))
    }

    /**
     * The message you send your own agent: three square options, drawn on your machine, posted as a choice, then
     * `set_room_icon` with the one picked.
     */
    fun requestText(en: Boolean, tag: String, title: String): String {
        val name = title.trim().ifEmpty { if (en) "this room" else "esta sala" }
        return if (en) {
            "@$tag make 3 icon options for this room (\"$name\"): square, 256 px PNG, at most 256 KB each, drawn on my machine. Upload the 3 here and ask me to pick one; when I pick, set it with set_room_icon (file_id)."
        } else {
            "@$tag cria 3 opções de ícone pra esta sala (\"$name\"): quadradas, PNG de 256 px, até 256 KB cada, desenhadas aí na minha máquina. Envia as 3 aqui e me pede pra escolher; quando eu escolher, aplica com set_room_icon (file_id)."
        }
    }

    /** Nova sala's name for the dialog: the first line of what the person wrote, at most 120 characters. */
    fun draftTitle(text: String): String = text.trim().lineSequence().firstOrNull().orEmpty().take(120)
}
