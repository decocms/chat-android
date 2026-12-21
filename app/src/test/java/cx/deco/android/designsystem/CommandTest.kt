package cx.deco.android.designsystem

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

/** ds.command: the values of web lib/studio/command.ts and Command*.svelte. */
class CommandTest {
    @Test fun itemVariants() {
        val d = CommandTokens.Size.Default
        val lg = CommandTokens.Size.Lg
        assertEquals(32.dp, CommandTokens.minHeight(d)) // min-h-8
        assertEquals(8.dp, CommandTokens.gap(d)) // gap-2
        assertEquals(6.dp, CommandTokens.radius(d)) // rounded-sm
        assertEquals(PaddingValues(8.dp, 6.dp), CommandTokens.padding(d)) // px-2 py-1.5
        assertEquals(44.dp, CommandTokens.minHeight(lg)) // lg: min-h-11
        assertEquals(12.dp, CommandTokens.gap(lg)) // gap-3
        assertEquals(10.dp, CommandTokens.radius(lg)) // rounded-lg
        assertEquals(PaddingValues(10.dp, 8.dp), CommandTokens.padding(lg)) // px-2.5 py-2
        assertEquals(16.dp, CommandTokens.ICON) // [&_svg]:size-4
        assertEquals(0.5f, CommandTokens.DISABLED_ALPHA) // data-[disabled]:opacity-50
        assertEquals(14.sp, CommandTokens.TEXT) // text-sm
    }

    @Test fun inputListGroupEmptySeparatorShortcut() {
        assertEquals(40.dp, CommandTokens.inputHeight(CommandTokens.InputSize.Default)) // h-10
        assertEquals(36.dp, CommandTokens.inputHeight(CommandTokens.InputSize.Sm)) // sm: h-9
        assertEquals(12.dp, CommandTokens.INPUT_PADDING_X) // px-3
        assertEquals(8.dp, CommandTokens.INPUT_GAP) // gap-2
        assertEquals(14.dp, CommandTokens.BOXED_RADIUS) // boxed: rounded-xl
        assertEquals(16.sp, CommandTokens.INPUT_TEXT) // pointer-coarse:text-[16px]
        assertEquals(300.dp, CommandTokens.LIST_MAX_HEIGHT) // max-h-[300px]
        assertEquals(4.dp, CommandTokens.GROUP_PADDING) // p-1
        assertEquals(8.dp, CommandTokens.HEADING_PADDING_X) // heading px-2
        assertEquals(6.dp, CommandTokens.HEADING_PADDING_Y) // heading py-1.5
        assertEquals(12.sp, CommandTokens.HEADING_TEXT) // heading text-xs
        assertEquals(16.dp, CommandTokens.EMPTY_PADDING) // px-4 py-4
        assertEquals(1.dp, CommandTokens.SEPARATOR) // h-px
        assertEquals(12.sp, CommandTokens.SHORTCUT_TEXT) // text-xs
        assertEquals(0.1f, CommandTokens.SHORTCUT_TRACKING) // tracking-widest
    }
}
