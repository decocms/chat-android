package cx.deco.android.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** ds.spinner, ds.skeleton, ds.chip: decocms/chat web/lib/studio spinner.ts, Spinner.svelte, Skeleton.svelte, chip.ts. */
class AtomsTest {
    @Test fun spinnerIsTheWebs() {
        assertEquals(28.dp, Atoms.SPINNER) // size-7
        assertEquals(0.0908f, Atoms.SPINNER_STROKE) // 9.08 of the 100 box
        assertEquals(0.2f, Atoms.SPINNER_TRACK_ALPHA) // opacity="0.2"
        assertEquals(1000, Atoms.SPIN_MS) // animate-spin
        assertEquals(1500, Atoms.SPIN_REDUCED_MS) // motion-reduce:[animation-duration:1.5s]
    }

    @Test fun skeletonAndChip() {
        assertEquals(2000, Atoms.PULSE_MS) // animate-pulse
        assertEquals(8.dp, Atoms.SKELETON_RADIUS) // rounded-md
        assertEquals(24.dp, Atoms.CHIP_HEIGHT) // h-6
        assertEquals(8.dp, Atoms.CHIP_PADDING) // px-2
    }
}
