package com.elitedarkkaiser.redmagic.ui.glassbar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * How far the tab bar has folded down to the single bubble it leaves: 0 is fully out, 1 fully
 * folded. Both styles of bar fold, the floating one to a bubble beside the Settings button and the
 * docked one to a bubble where that button would be.
 *
 * The scroll does not move the bar. It moves the place the bar is heading for ([target]), and the
 * bar follows that on a spring ([progress]). Dragged slowly, the two stay together and the bar
 * tracks the finger. Flung, the target is at the far end within a frame or two and the bar still
 * takes a spring's time to get there, where a bar tied straight to the scroll would simply appear
 * at the other end. Every new target picks the spring up at the speed it was already moving, so a
 * change of direction part way through bends the motion instead of restarting it.
 *
 * Read in layout and graphics-layer blocks only, so moving it re-measures the one surface that
 * changes size and redraws the rest, with no recomposition.
 */
@Stable
class BarCollapseState {

    private val animation = Animatable(0f, RestThreshold)

    /**
     * Where the bar is now. Runs a little under 0 at the end of an unfold: the spring's overshoot
     * is the bar's bounce, and the bar is drawn that much longer for it.
     */
    val progress: Float get() = animation.value

    /** Where the bar is heading: 0 out, 1 folded, between the two while the scroll is deciding. */
    var target = 0f
        private set

    /**
     * How far along the scroll's track the content is, in dp. The track is the fold itself with a
     * dead stretch at each end, so the bar leaves either end only on a scroll that means it.
     */
    private var travel = 0f

    /** Set by the bar's composition, which owns the frame clock the spring runs on. */
    internal var scope: CoroutineScope? = null
        set(value) {
            field = value
            follow()
        }

    private var following: Job? = null
    private var followed = 0f

    /** The content moved by [deltaDp], positive for scrolling down. */
    fun scrollBy(deltaDp: Float) {
        if (deltaDp == 0f) return
        travel = (travel + deltaDp).coerceIn(0f, TravelDp)
        target = ((travel - SlopDp) / FoldDp).coerceIn(0f, 1f)
        follow()
    }

    /** Sends the bar all the way to one end, from wherever it is. */
    fun settle(collapsed: Boolean) {
        travel = if (collapsed) TravelDp else 0f
        target = if (collapsed) 1f else 0f
        follow()
    }

    /** Puts the bar at [value] with no motion, to look at one stage of the fold on its own. */
    internal suspend fun snapTo(value: Float) {
        following?.cancel()
        target = value.coerceIn(0f, 1f)
        travel = SlopDp + FoldDp * target
        animation.snapTo(value)
    }

    private fun follow() {
        val scope = scope ?: return
        val to = target
        val running = following?.isActive == true
        if (running && followed == to) return
        if (!running && animation.value == to) return
        followed = to
        // Folding lands dead on: a bubble that wobbles in size reads as a glitch. Unfolding runs a
        // little past, so the bar arrives with some weight and settles back.
        val spec = if (to > animation.value) FoldSpring else UnfoldSpring
        // Not cancelled first. The new run takes the old one's speed as it starts and only then
        // replaces it; cancelling here would hand it a bar at rest.
        following = scope.launch { animation.animateTo(to, spec) }
    }

    private companion object {
        /** Scroll that folds the bar from one end to the other. */
        const val FoldDp = 72f

        /** Scroll ignored at each end before the bar starts to leave it. */
        const val SlopDp = 12f

        const val TravelDp = FoldDp + SlopDp * 2f

        /** Fine enough that the last step of a settle is under a pixel of the bar's width. */
        const val RestThreshold = 0.0005f

        val FoldSpring = spring(dampingRatio = 1f, stiffness = 420f, visibilityThreshold = RestThreshold)
        val UnfoldSpring = spring(dampingRatio = 0.72f, stiffness = 380f, visibilityThreshold = RestThreshold)
    }
}
