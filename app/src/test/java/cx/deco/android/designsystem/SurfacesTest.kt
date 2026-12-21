package cx.deco.android.designsystem

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

/** ds.card, ds.elevation (menus, dialogs): decocms/chat web/lib/studio card.ts, DropdownMenu*, AlertDialog*. */
class SurfacesTest {
    @Test fun cardMenuAndDialogAreTheWebs() {
        assertEquals(16.dp, DecoSurfaces.CARD_RADIUS) // rounded-surface
        assertEquals(10.dp, DecoSurfaces.MENU_RADIUS) // rounded-lg
        assertEquals(8.dp, DecoSurfaces.MENU_ITEM_PADDING) // px-2
        assertEquals(16.dp, DecoSurfaces.DIALOG_RADIUS) // rounded-2xl
        assertEquals(24.dp, DecoSurfaces.DIALOG_PADDING) // p-6
        assertEquals(20.dp, DecoSurfaces.DIALOG_GAP) // gap-5
        assertEquals(22.sp, DecoSurfaces.DIALOG_TITLE) // text-[1.375rem]
    }
}
