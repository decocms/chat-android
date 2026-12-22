package cx.deco.android.features.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** Positions of the composers still on screen. During a pane transition, prefer the one that arrived last. */
internal class ComposerAnchors {
    private var positions by mutableStateOf(emptyMap<Any, Float>())

    val top: Float? get() = positions.values.lastOrNull()

    fun place(owner: Any, top: Float) {
        positions = positions + (owner to top)
    }

    fun remove(owner: Any) {
        positions = positions - owner
    }
}

/** The room's composer anchors in window pixels. Without an anchor, avisos sit above the room's bottom bar. */
internal val LocalComposerAnchors = staticCompositionLocalOf<ComposerAnchors?> { null }
