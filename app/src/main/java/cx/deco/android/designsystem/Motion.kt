package cx.deco.android.designsystem

import android.provider.Settings
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * system.reduced-motion: Android's "Remove animations" (accessibility) sets the
 * animator scale to 0. Compose's own animations already follow that scale and
 * finish at once; this flag is for motion that is not an animation, like a
 * card tilting under the finger, which should then stay still.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f
    }
}

/**
 * The app's one motion scale, so opening, closing and minimizing feel the same
 * everywhere. From the web (decocms/chat `web/styles/tailwind.css`): small things
 * 150 ms ease-out-cubic (`--vb-ease-out-cubic`, the web's `duration-150`),
 * expanding 220 / collapsing 180 ms (accordion), and surfaces that travel (a
 * pane, a screen, a drawer) 300 ms on `--ease-drawer`, the iOS sheet curve.
 * Leaving is a little faster than arriving. Use these, not ad-hoc `tween`s.
 *
 * Reduced motion: every spec here is a `tween`, so the system's animator scale
 * (0 with "Remover animações") makes it instant.
 */
object Motion {
    /** A press, a chip, a fade: `duration-150`. */
    const val FAST = 150
    /** Something that grows in place (a banner, a row, a menu): `accordion-down`. */
    const val EXPAND = 220
    /** Its way back: `accordion-up`. */
    const val COLLAPSE = 180
    /** A surface that travels in: a screen, a pane, a drawer. */
    const val ENTER = 300
    /** The same surface going away. */
    const val EXIT = 250

    /** A new message coming into the chat (web #754): the same as a notice arriving in the user center. */
    const val ARRIVE = 360
    /** The long-message fold uses the web duration in both directions. */
    const val MESSAGE_FOLD = 320
    /** What is left of a motion with "reduce motion" on: a short fade (web `motion-reduce`). */
    const val REDUCED = 140

    /** `--vb-ease-out-cubic`: most things. */
    val EaseOut: Easing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)
    /** `--ease-drawer` (vaul, iOS sheets): fast start, long settle. */
    val EaseDrawer: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
    /** `--vb-ease-in-cubic`: something leaving for good. */
    val EaseIn: Easing = CubicBezierEasing(0.55f, 0.055f, 0.675f, 0.19f)

    fun <T> fast(): FiniteAnimationSpec<T> = tween(FAST, easing = EaseOut)
    fun <T> expand(): FiniteAnimationSpec<T> = tween(EXPAND, easing = EaseOut)
    fun <T> collapse(): FiniteAnimationSpec<T> = tween(COLLAPSE, easing = EaseOut)
    fun <T> enter(): FiniteAnimationSpec<T> = tween(ENTER, easing = EaseDrawer)
    fun <T> exit(): FiniteAnimationSpec<T> = tween(EXIT, easing = EaseDrawer)
    fun <T> messageFold(): FiniteAnimationSpec<T> = tween(MESSAGE_FOLD, easing = CubicBezierEasing(0.22f, 0.78f, 0.23f, 1f))

    /** How far the screen underneath drifts while another covers it (iOS push: about a third). */
    private const val UNDER = 4

    // Screens (navigation): the new one comes in from the end over the old, which drifts back a little and dims
    // out; back is the reverse. The same as a pane over the chat on a phone.
    val push: EnterTransition = slideInHorizontally(enter<IntOffset>()) { it } + fadeIn(fast())
    val pushOut: ExitTransition = slideOutHorizontally(enter<IntOffset>()) { -it / UNDER } + fadeOut(enter())
    val popIn: EnterTransition = slideInHorizontally(exit<IntOffset>()) { -it / UNDER } + fadeIn(exit())
    val pop: ExitTransition = slideOutHorizontally(exit<IntOffset>()) { it } + fadeOut(tween(EXIT, easing = EaseIn))

    /** A pane beside the chat (wider screens): it opens from the end, the chat gives it room. */
    val sideIn: EnterTransition = expandHorizontally(enter<IntSize>(), expandFrom = Alignment.Start) + fadeIn(fast())
    val sideOut: ExitTransition = shrinkHorizontally(exit<IntSize>(), shrinkTowards = Alignment.Start) + fadeOut(fast())

    /** Something that grows in place and folds away (a banner, a bar above the composer). */
    val reveal: EnterTransition = expandVertically(expand<IntSize>()) + fadeIn(expand())
    val conceal: ExitTransition = shrinkVertically(collapse<IntSize>()) + fadeOut(collapse())

    /** A small thing that pops in (a card, a chip): the web's `starting:scale-95 starting:opacity-0`. */
    val popUp: EnterTransition = scaleIn(fast(), initialScale = 0.95f) + fadeIn(fast())
    val popAway: ExitTransition = scaleOut(fast(), targetScale = 0.95f) + fadeOut(fast())

    /**
     * chat.messages (web #754, #760): a new message grows from no height, fading in and scaling from 96%, in 360 ms;
     * the ones above slide. With reduced motion only a 140 ms fade.
     */
    fun arrive(reduced: Boolean): EnterTransition =
        if (reduced) {
            fadeIn(tween(REDUCED))
        } else {
            expandVertically(tween(ARRIVE, easing = EaseOut), expandFrom = Alignment.Top) +
                fadeIn(tween(ARRIVE, easing = EaseOut)) +
                scaleIn(tween(ARRIVE, easing = EaseOut), initialScale = 0.96f)
        }

    /** chat.reactions (web #760): a new chip pops 0 → 115% → 100%; its number rolls. */
    const val POP = 320
    val popScale: FiniteAnimationSpec<Float> = androidx.compose.animation.core.keyframes {
        durationMillis = POP
        0f at 0 using EaseOut
        1.15f at POP * 6 / 10 using EaseOut
        1f at POP
    }

    /** One content for another in the same place (the thread on screen): a quick cross-fade. */
    fun <S> crossfade(): AnimatedContentTransitionScope<S>.() -> ContentTransform = {
        (fadeIn(fast()) togetherWith fadeOut(tween(FAST / 2, easing = EaseOut))).using(SizeTransform(clip = false))
    }

    /** Forward = [push] over [pushOut]; back = [popIn] over [pop]. */
    fun navigate(forward: Boolean): ContentTransform =
        if (forward) push togetherWith pushOut else (popIn togetherWith pop).apply { targetContentZIndex = -1f }
}
