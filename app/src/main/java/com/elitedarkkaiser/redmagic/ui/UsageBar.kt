package com.elitedarkkaiser.redmagic.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.widget.LinearLayout

/**
 * A rounded fill bar for a 0–100 reading, drawn rather than composed: this sits in the plain-View
 * Home tab beside a stack of TextViews, where a ComposeView per bar would be three extra
 * compositions for something that is two rounded rectangles.
 *
 * Colours come from [M3], so it follows Material You like everything else, and are read on every
 * draw so a Pure Black toggle -- which rebuilds the tab -- lands without a stale palette.
 */
class UsageBar(context: Context, private val accent: (M3) -> Int = { it.primary }) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private val m3 = M3(context)

    private var percent: Int = 0

    /** What is drawn, 0 to 1. The reading itself, or on its way to one (see [glideTo]). */
    private var shown = 0f
    private var glide: android.animation.ValueAnimator? = null

    /** Told what is drawn whenever it changes, for a figure shown beside the bar to keep step. */
    var onShown: ((Float) -> Unit)? = null

    init {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            m3.dp(8)
        ).apply { topMargin = m3.dp(8) }
    }

    fun setPercent(value: Int) {
        val clamped = value.coerceIn(0, 100)
        if (clamped == percent) return
        percent = clamped
        glide?.cancel()
        show(clamped / 100f)
    }

    /**
     * Moves the fill to [fraction], 0 to 1, over [millis] instead of at once. For progress, which
     * arrives a step at a time and reads as one motion when the bar travels between the steps.
     * [ease] is how it travels: decelerating by default, so it sets off at once and settles.
     *
     * At once after all when motion is switched off in Settings.
     */
    fun glideTo(
        fraction: Float,
        millis: Long = 320L,
        ease: android.animation.TimeInterpolator = android.view.animation.DecelerateInterpolator(1.6f)
    ) {
        val to = fraction.coerceIn(0f, 1f)
        glide?.cancel()
        percent = (to * 100f).toInt()
        val still = MotionPrefs.effective(context) == MotionPrefs.Preset.OFF
        if (still || millis <= 0L || !isAttachedToWindow) {
            show(to)
            return
        }
        glide = android.animation.ValueAnimator.ofFloat(shown, to).apply {
            duration = millis
            interpolator = ease
            addUpdateListener { show(it.animatedValue as Float) }
            start()
        }
    }

    private fun show(fraction: Float) {
        if (fraction == shown) return
        shown = fraction
        invalidate()
        onShown?.invoke(fraction)
    }

    override fun onDetachedFromWindow() {
        // An animator left running would go on holding this view after its page has gone.
        glide?.cancel()
        super.onDetachedFromWindow()
    }

    /**
     * M3's determinate linear progress indicator: the active indicator in the accent, then a 4dp
     * gap, then the track in secondaryContainer, closed off by the stop indicator -- a 4dp dot in
     * the accent that marks where full is, so the end of the track reads even where its own colour
     * is close to the card's.
     */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val h = height.toFloat()
        val w = width.toFloat()
        val radius = h / 2f
        val gap = m3.dpF(TRACK_GAP_DP)
        val accentColor = accent(m3)

        // Never narrower than the bar is tall: below that the rounded caps eat the fill entirely
        // and a small-but-real reading draws as nothing at all.
        // Floor first, then cap, rather than coerceIn(h, w): that throws whenever the bar is
        // narrower than it is tall, which a squeezed or not-yet-laid-out bar can be.
        val filled = if (shown <= 0f) 0f else (w * shown).coerceAtLeast(h).coerceAtMost(w)
        val trackStart = if (filled > 0f) filled + gap else 0f

        if (trackStart < w) {
            paint.color = m3.secondaryContainer
            bounds.set(trackStart, 0f, w, h)
            canvas.drawRoundRect(bounds, radius, radius, paint)

            // The stop indicator, centred in the track's rounded end.
            val stop = m3.dpF(STOP_DP) / 2f
            if (w - trackStart >= h) {
                paint.color = accentColor
                canvas.drawCircle(w - radius, radius, stop, paint)
            }
        }

        if (filled > 0f) {
            paint.color = accentColor
            bounds.set(0f, 0f, filled, h)
            canvas.drawRoundRect(bounds, radius, radius, paint)
        }
    }

    private companion object {
        /** The space between the active indicator and the track, and the stop dot's size. */
        const val TRACK_GAP_DP = 4f
        const val STOP_DP = 4f
    }
}
