package cx.deco.android.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ds.badge and ds.collapsible: decocms/chat web/lib/studio badge.ts, BotTag.svelte, CollapsibleContent.svelte. */
class TagsTest {
    @Test fun badgeSizesAndTones() {
        assertEquals(listOf(18.dp, 22.dp, 24.dp), DecoTag.Size.entries.map { it.height }) // h-4.5, h-5.5, h-6
        assertEquals(listOf(6.dp, 8.dp, 10.dp), DecoTag.Size.entries.map { it.padding }) // px-1.5, px-2, px-2.5
        assertEquals(listOf(11.sp, 12.sp, 14.sp), DecoTag.Size.entries.map { it.text })
        assertEquals(6.dp, DecoTag.DOT) // before:size-1.5
        assertNull(DecoTag.tone(DecoTag.Variant.Default, false))
        assertNull(DecoTag.tone(DecoTag.Variant.Muted, true))
        assertEquals(DecoColors.Light.success, DecoTag.tone(DecoTag.Variant.Success, false))
        assertEquals(DecoColors.Dark.destructive, DecoTag.tone(DecoTag.Variant.Destructive, true))
        assertEquals(Color(0xFF6A58D6), DecoTag.tone(DecoTag.Variant.Agent, false)) // --vb-brand-purple-text
        assertEquals(Color(0xFF8CAA25), DecoTag.tone(DecoTag.Variant.Lime, false)) // --vb-brand-soft
        assertEquals(10.sp, DecoTag.BOT_TEXT) // text-[0.625rem]
    }

    @Test fun collapsibleTiming() {
        assertEquals(200, DecoCollapsible.DURATION) // collapsible-down 0.2s ease-out
        assertEquals(300, DecoCollapsible.CHEVRON) // duration-300
    }
}
