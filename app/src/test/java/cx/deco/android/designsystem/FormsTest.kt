package cx.deco.android.designsystem

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

/** ds.input, ds.textarea, ds.label, ds.checkbox, ds.radio-group, ds.slider: decocms/chat web/lib/studio. */
class FormsTest {
    @Test fun inputIsTheWebs() {
        assertEquals(36.dp, DecoInput.HEIGHT) // --vb-studio-control-height 2.25rem
        assertEquals(64.dp, DecoInput.AREA_MIN) // Textarea min-h-16
        assertEquals(12.dp, DecoInput.PADDING_X) // px-3
        assertEquals(8.dp, DecoInput.AREA_PADDING_Y) // py-2
        assertEquals(10.dp, DecoInput.RADIUS) // --vb-studio-control-radius .625rem
        assertEquals(16.sp, DecoInput.TEXT) // pointer-coarse:text-[16px]
        assertEquals(8.dp, DecoInput.LABEL_GAP) // gap-2
    }

    @Test fun controlsAreTheWebs() {
        assertEquals(16.dp, DecoControls.BOX) // size-4
        assertEquals(4.dp, DecoControls.CHECK_RADIUS) // rounded-[4px]
        assertEquals(1.5f, DecoControls.LINE) // inset 1.5px
        assertEquals(6.dp, DecoControls.DOT) // size-1.5
        assertEquals(32.dp, DecoControls.SWITCH_W) // w-8
        assertEquals(18.dp, DecoControls.SWITCH_H) // h-[1.125rem]
        assertEquals(14.dp, DecoControls.THUMB) // size-3.5, translate-x-3.5
        assertEquals(4.dp, DecoControls.TRACK) // h-1
        assertEquals(16.dp, DecoControls.SLIDER_THUMB) // size-4
        assertEquals(0.5f, DecoControls.DISABLED_ALPHA) // disabled:opacity-50
    }
}
