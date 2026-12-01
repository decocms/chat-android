package cx.deco.android.features.agents

/**
 * sandboxes.terminal: a small VT100/xterm screen, so the pty's output keeps its
 * colors, its cursor and full-screen programs (top, vim, less) instead of being
 * flattened to text. Pure and JVM-tested; the dialog draws [lines] and [cursor].
 *
 * Covers what a shell and the usual TUIs send: printable text with autowrap,
 * CR/LF/BS/TAB, SGR (bold, dim, italic, underline, inverse, 16/256/true colors),
 * cursor moves and saves, erase in line/display, insert/delete chars and lines,
 * scroll regions, the alternate screen and cursor visibility. OSC titles and
 * charset switches are swallowed. The web uses xterm.js for the same socket.
 */
class TerminalScreen(cols: Int = 80, rows: Int = 24, private val scrollbackLimit: Int = 2000) {
    /** A color: [DEFAULT], a palette index 0–255, or [rgb] for a true color. */
    data class Style(
        val fg: Int = DEFAULT,
        val bg: Int = DEFAULT,
        val bold: Boolean = false,
        val dim: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val inverse: Boolean = false,
    )

    data class Cell(val char: Char = ' ', val style: Style = PLAIN)

    /** A run of characters with one style, for drawing a line as few spans. */
    data class Run(val text: String, val style: Style)

    var cols = cols.coerceAtLeast(1); private set
    var rows = rows.coerceAtLeast(1); private set

    private var grid: Array<Array<Cell>> = blank(this.rows, this.cols)
    private val scrollback = ArrayDeque<Array<Cell>>()
    private var saved: Array<Array<Cell>>? = null // the main screen while the alternate one is up

    var cursorRow = 0; private set
    var cursorCol = 0; private set
    var cursorVisible = true; private set
    private var pendingWrap = false
    private var style = PLAIN
    private var savedCursor = Triple(0, 0, PLAIN)
    private var top = 0
    private var bottom = this.rows - 1

    // Parser state across chunks: an escape can be split between frames.
    private enum class Mode { Text, Esc, Csi, Osc, OscEsc, Charset }
    private var mode = Mode.Text
    private val params = StringBuilder()

    /** True while a full-screen program owns the alternate screen (no scrollback there). */
    val alternate: Boolean get() = saved != null

    /** Scrollback lines (oldest first), then the screen rows, each as styled runs; trailing blanks trimmed. */
    fun lines(): List<List<Run>> =
        scrollback.map { runs(it, 0) } + grid.mapIndexed { y, row -> runs(row, if (y == cursorRow) cursorCol else 0) }

    /** The cursor's line within [lines], or null when hidden. */
    val cursorLine: Int? get() = if (cursorVisible) scrollback.size + cursorRow else null

    /** The screen as plain text (tests and copy). */
    fun text(): String = lines().joinToString("\n") { line -> line.joinToString("") { it.text } }.trimEnd('\n')

    fun resize(newCols: Int, newRows: Int) {
        val c = newCols.coerceAtLeast(1)
        val r = newRows.coerceAtLeast(1)
        if (c == cols && r == rows) return
        val old = grid
        // Rows that no longer fit go to the scrollback, keeping the cursor's line on screen.
        val drop = (cursorRow + 1 - r).coerceAtLeast(0)
        if (!alternate) for (i in 0 until drop) pushScrollback(old[i])
        grid = Array(r) { y -> Array(c) { x -> old.getOrNull(y + drop)?.getOrNull(x) ?: Cell() } }
        saved = saved?.let { s -> Array(r) { y -> Array(c) { x -> s.getOrNull(y)?.getOrNull(x) ?: Cell() } } }
        cols = c
        rows = r
        cursorRow = (cursorRow - drop).coerceIn(0, r - 1)
        cursorCol = cursorCol.coerceIn(0, c - 1)
        top = 0
        bottom = r - 1
        pendingWrap = false
    }

    fun feed(chunk: String) {
        for (ch in chunk) step(ch)
    }

    private fun step(ch: Char) {
        when (mode) {
            Mode.Text -> text(ch)
            Mode.Esc -> escape(ch)
            Mode.Csi -> if (ch in '@'..'~') {
                csi(ch, params.toString())
                params.setLength(0)
                mode = Mode.Text
            } else if (ch == '\u001b') {
                params.setLength(0)
                mode = Mode.Esc
            } else {
                params.append(ch)
            }
            Mode.Osc -> when (ch) {
                '\u0007' -> mode = Mode.Text
                '\u001b' -> mode = Mode.OscEsc
                else -> Unit
            }
            Mode.OscEsc -> mode = if (ch == '\\') Mode.Text else Mode.Osc
            Mode.Charset -> mode = Mode.Text
        }
    }

    private fun text(ch: Char) {
        when (ch) {
            '\u001b' -> mode = Mode.Esc
            '\r' -> { cursorCol = 0; pendingWrap = false }
            '\n', '\u000b', '\u000c' -> lineFeed()
            '\b' -> { if (cursorCol > 0) cursorCol--; pendingWrap = false }
            '\t' -> { cursorCol = ((cursorCol / 8) + 1) * 8; if (cursorCol >= cols) cursorCol = cols - 1; pendingWrap = false }
            '\u0007', '\u0000', '\u000e', '\u000f', '\u007f' -> Unit
            else -> if (ch >= ' ') put(ch)
        }
    }

    private fun put(ch: Char) {
        if (pendingWrap) {
            cursorCol = 0
            lineFeed()
            pendingWrap = false
        }
        grid[cursorRow][cursorCol] = Cell(ch, style)
        if (cursorCol == cols - 1) pendingWrap = true else cursorCol++
    }

    private fun escape(ch: Char) {
        mode = Mode.Text
        when (ch) {
            '[' -> { params.setLength(0); mode = Mode.Csi }
            ']' -> mode = Mode.Osc
            '(', ')', '*', '+' -> mode = Mode.Charset
            '7' -> savedCursor = Triple(cursorRow, cursorCol, style)
            '8' -> restoreCursor()
            'D' -> lineFeed()
            'E' -> { cursorCol = 0; lineFeed() }
            'M' -> reverseIndex()
            'c' -> reset()
            else -> Unit
        }
    }

    private fun csi(final: Char, raw: String) {
        val private = raw.startsWith("?")
        val body = raw.trimStart('?', '>', '=', '!')
        val args = if (body.isEmpty()) emptyList() else body.split(';').map { it.toIntOrNull() }
        fun arg(i: Int, default: Int) = args.getOrNull(i)?.takeIf { it != 0 } ?: default
        if (final != 'm') pendingWrap = false
        when (final) {
            'm' -> if (!private) sgr(args)
            'A' -> cursorRow = (cursorRow - arg(0, 1)).coerceAtLeast(if (cursorRow >= top) top else 0)
            'B', 'e' -> cursorRow = (cursorRow + arg(0, 1)).coerceAtMost(if (cursorRow <= bottom) bottom else rows - 1)
            'C', 'a' -> cursorCol = (cursorCol + arg(0, 1)).coerceAtMost(cols - 1)
            'D' -> cursorCol = (cursorCol - arg(0, 1)).coerceAtLeast(0)
            'E' -> { cursorRow = (cursorRow + arg(0, 1)).coerceAtMost(rows - 1); cursorCol = 0 }
            'F' -> { cursorRow = (cursorRow - arg(0, 1)).coerceAtLeast(0); cursorCol = 0 }
            'G', '`' -> cursorCol = (arg(0, 1) - 1).coerceIn(0, cols - 1)
            'd' -> cursorRow = (arg(0, 1) - 1).coerceIn(0, rows - 1)
            'H', 'f' -> { cursorRow = (arg(0, 1) - 1).coerceIn(0, rows - 1); cursorCol = (arg(1, 1) - 1).coerceIn(0, cols - 1) }
            'J' -> eraseDisplay(args.getOrNull(0) ?: 0)
            'K' -> eraseLine(args.getOrNull(0) ?: 0)
            'X' -> for (x in cursorCol until (cursorCol + arg(0, 1)).coerceAtMost(cols)) grid[cursorRow][x] = blankCell()
            'P' -> deleteChars(arg(0, 1))
            '@' -> insertChars(arg(0, 1))
            'L' -> if (cursorRow in top..bottom) repeat(arg(0, 1)) { scrollDown(cursorRow, bottom) }
            'M' -> if (cursorRow in top..bottom) repeat(arg(0, 1)) { scrollUp(cursorRow, bottom, keep = false) }
            'S' -> repeat(arg(0, 1)) { scrollUp(top, bottom, keep = false) }
            'T' -> repeat(arg(0, 1)) { scrollDown(top, bottom) }
            'r' -> if (!private) {
                val t = (arg(0, 1) - 1).coerceIn(0, rows - 1)
                val b = (arg(1, rows) - 1).coerceIn(0, rows - 1)
                if (t < b) { top = t; bottom = b; cursorRow = 0; cursorCol = 0 }
            }
            's' -> if (!private) savedCursor = Triple(cursorRow, cursorCol, style)
            'u' -> if (!private) restoreCursor()
            'h', 'l' -> if (private) mode(args, final == 'h')
            else -> Unit
        }
    }

    private fun mode(args: List<Int?>, on: Boolean) {
        for (m in args) when (m) {
            25 -> cursorVisible = on
            1049, 1047, 47 -> if (on) enterAlternate() else leaveAlternate()
            else -> Unit
        }
    }

    private fun enterAlternate() {
        if (saved != null) return
        savedCursor = Triple(cursorRow, cursorCol, style)
        saved = grid
        grid = blank(rows, cols)
        cursorRow = 0
        cursorCol = 0
    }

    private fun leaveAlternate() {
        val main = saved ?: return
        grid = main
        saved = null
        top = 0
        bottom = rows - 1
        restoreCursor()
    }

    private fun restoreCursor() {
        val (r, c, s) = savedCursor
        cursorRow = r.coerceIn(0, rows - 1)
        cursorCol = c.coerceIn(0, cols - 1)
        style = s
        pendingWrap = false
    }

    private fun sgr(args: List<Int?>) {
        if (args.isEmpty()) { style = PLAIN; return }
        var i = 0
        while (i < args.size) {
            when (val a = args[i] ?: 0) {
                0 -> style = PLAIN
                1 -> style = style.copy(bold = true)
                2 -> style = style.copy(dim = true)
                3 -> style = style.copy(italic = true)
                4 -> style = style.copy(underline = true)
                7 -> style = style.copy(inverse = true)
                22 -> style = style.copy(bold = false, dim = false)
                23 -> style = style.copy(italic = false)
                24 -> style = style.copy(underline = false)
                27 -> style = style.copy(inverse = false)
                in 30..37 -> style = style.copy(fg = a - 30)
                39 -> style = style.copy(fg = DEFAULT)
                in 40..47 -> style = style.copy(bg = a - 40)
                49 -> style = style.copy(bg = DEFAULT)
                in 90..97 -> style = style.copy(fg = a - 90 + 8)
                in 100..107 -> style = style.copy(bg = a - 100 + 8)
                38, 48 -> {
                    val color = when (args.getOrNull(i + 1)) {
                        5 -> args.getOrNull(i + 2)?.coerceIn(0, 255).also { i += 2 }
                        2 -> {
                            val r = args.getOrNull(i + 2) ?: 0
                            val g = args.getOrNull(i + 3) ?: 0
                            val b = args.getOrNull(i + 4) ?: 0
                            i += 4
                            rgb(r, g, b)
                        }
                        else -> null
                    }
                    if (color != null) style = if (a == 38) style.copy(fg = color) else style.copy(bg = color)
                }
                else -> Unit
            }
            i++
        }
    }

    private fun lineFeed() {
        if (cursorRow == bottom) scrollUp(top, bottom, keep = true) else if (cursorRow < rows - 1) cursorRow++
    }

    private fun reverseIndex() {
        if (cursorRow == top) scrollDown(top, bottom) else if (cursorRow > 0) cursorRow--
    }

    /** Moves rows [from]..[to] up by one; the top one goes to the scrollback when it is the whole main screen scrolling. */
    private fun scrollUp(from: Int, to: Int, keep: Boolean) {
        if (keep && from == 0 && !alternate) pushScrollback(grid[0])
        for (y in from until to) grid[y] = grid[y + 1]
        grid[to] = blankRow()
    }

    private fun scrollDown(from: Int, to: Int) {
        for (y in to downTo from + 1) grid[y] = grid[y - 1]
        grid[from] = blankRow()
    }

    private fun pushScrollback(row: Array<Cell>) {
        scrollback.addLast(row)
        while (scrollback.size > scrollbackLimit) scrollback.removeFirst()
    }

    private fun eraseDisplay(how: Int) {
        when (how) {
            0 -> { eraseLine(0); for (y in cursorRow + 1 until rows) grid[y] = blankRow() }
            1 -> { eraseLine(1); for (y in 0 until cursorRow) grid[y] = blankRow() }
            2 -> for (y in 0 until rows) grid[y] = blankRow()
            3 -> scrollback.clear()
        }
    }

    private fun eraseLine(how: Int) {
        val range = when (how) {
            0 -> cursorCol until cols
            1 -> 0..cursorCol
            else -> 0 until cols
        }
        for (x in range) grid[cursorRow][x] = blankCell()
    }

    private fun deleteChars(n: Int) {
        val row = grid[cursorRow]
        for (x in cursorCol until cols) row[x] = if (x + n < cols) row[x + n] else blankCell()
    }

    private fun insertChars(n: Int) {
        val row = grid[cursorRow]
        for (x in cols - 1 downTo cursorCol) row[x] = if (x - n >= cursorCol) row[x - n] else blankCell()
    }

    private fun reset() {
        grid = blank(rows, cols)
        scrollback.clear()
        saved = null
        cursorRow = 0
        cursorCol = 0
        cursorVisible = true
        style = PLAIN
        top = 0
        bottom = rows - 1
        pendingWrap = false
    }

    /** Erasing paints with the current background (xterm's "bce"). */
    private fun blankCell() = if (style.bg == DEFAULT) BLANK else Cell(' ', PLAIN.copy(bg = style.bg))
    private fun blankRow() = Array(cols) { blankCell() }

    /** A row's runs up to its last non-blank cell, or at least [keep] cells (the cursor's row keeps what is before it). */
    private fun runs(row: Array<Cell>, keep: Int): List<Run> {
        var end = row.size
        while (end > keep && row[end - 1] == BLANK) end--
        val out = mutableListOf<Run>()
        val text = StringBuilder()
        var current: Style? = null
        for (x in 0 until end) {
            val cell = row[x]
            if (cell.style != current && text.isNotEmpty()) {
                out += Run(text.toString(), current!!)
                text.setLength(0)
            }
            current = cell.style
            text.append(cell.char)
        }
        if (text.isNotEmpty()) out += Run(text.toString(), current!!)
        return out
    }

    companion object {
        const val DEFAULT = -1
        private const val TRUE_COLOR = 0x01000000
        val PLAIN = Style()
        private val BLANK = Cell()

        fun rgb(r: Int, g: Int, b: Int): Int = TRUE_COLOR or ((r and 0xff) shl 16) or ((g and 0xff) shl 8) or (b and 0xff)

        private fun blank(rows: Int, cols: Int) = Array(rows) { Array(cols) { BLANK } }

        /** xterm's 16 colors (a dark theme, close to the web's xterm.js defaults). */
        private val ANSI = intArrayOf(
            0x000000, 0xcd3131, 0x0dbc79, 0xe5e510, 0x2472c8, 0xbc3fbc, 0x11a8cd, 0xe5e5e5,
            0x666666, 0xf14c4c, 0x23d18b, 0xf5f543, 0x3b8eea, 0xd670d6, 0x29b8db, 0xffffff,
        )
        private val CUBE = intArrayOf(0, 95, 135, 175, 215, 255)

        /** A color's 0xRRGGBB, or null for [DEFAULT]. */
        fun argb(color: Int): Int? = when {
            color == DEFAULT -> null
            color and TRUE_COLOR != 0 -> color and 0xffffff
            color < 16 -> ANSI[color]
            color < 232 -> (color - 16).let { CUBE[it / 36] shl 16 or (CUBE[it / 6 % 6] shl 8) or CUBE[it % 6] }
            else -> (8 + (color - 232) * 10).let { it shl 16 or (it shl 8) or it }
        }
    }
}
