package com.elitedarkkaiser.redmagic.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One thing the guide asks for or offers, as a card that is tapped: an icon in its shape, what it
 * is and what it is for, a word on how much it matters, and a tick.
 *
 * It has two looks. Not given, it is a quiet outlined card with a ring where the tick will go.
 * Given, it takes the theme's colour and a firmer edge, the icon goes from a grey circle to its
 * own shape, and the ring fills in. The change between the two is what says the tap did something.
 *
 * What a tap does is for whoever makes the card to say, with [setOnClickListener].
 */
@SuppressLint("ViewConstructor")
internal class GuideCard(
    context: Context,
    private val m3: M3,
    title: String,
    body: String,
    glyph: String,
    shape: CardShape,
    tertiary: Boolean,
    /** A word or two on how much it matters, shown beside the title: "Needed", "Optional". */
    badge: String?
) : LinearLayout(context) {

    private val plate = GradientDrawable()
    private val icon = ShapeIcon(context, glyph, shape, tertiary)
    private val tick = TickCircle(context)
    private val titleView = TextView(context)
    private val bodyView = TextView(context)
    private val evaluator = ArgbEvaluator()

    // Read once. Each of these is looked up in the theme every time it is asked for, and the
    // change from one look to the other asks on every frame.
    private val offFill = m3.surfaceContainerHigh
    private val onFill = m3.primaryContainer
    private val offEdge = m3.outlineVariant
    private val onEdge = m3.primary
    private val offTitle = m3.onSurface
    private val offBody = m3.onSurfaceVariant
    private val onTitle = m3.onPrimaryContainer
    private val onBody = ColorUtils.setAlphaComponent(m3.onPrimaryContainer, 215)

    /** 0 is the look of a card not given and 1 of one that is. */
    private var tone = 0f
    private var toning: ValueAnimator? = null

    var on = false
        private set

    /** What a screen reader says of it in each state, after its words. */
    var states: Pair<String, String> = "On" to "Off"

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val corner = m3.dpF(M3.Metrics.groupCorner.toFloat())
        plate.shape = GradientDrawable.RECTANGLE
        plate.cornerRadius = corner
        val mask = GradientDrawable().apply {
            this.shape = GradientDrawable.RECTANGLE
            cornerRadius = corner
            setColor(Color.WHITE)
        }
        // Its own plain fill, and not the frosted one the app's cards have: that one shows the
        // app's moving background through it, and the guide is not standing on that.
        background = RippleDrawable(
            ColorStateList.valueOf(ColorUtils.setAlphaComponent(m3.onSurface, 26)), plate, mask
        )
        setPadding(m3.dp(M3.Space.md), m3.dp(14), m3.dp(M3.Space.md), m3.dp(14))
        minimumHeight = m3.dp(M3.Metrics.listTwoLine)

        addView(icon, LayoutParams(m3.dp(44), m3.dp(44)).apply { marginEnd = m3.dp(M3.Space.md) })

        titleView.text = title
        m3.styleText(titleView, M3.Type.titleMedium, offTitle)
        titleView.maxLines = 1
        titleView.ellipsize = TextUtils.TruncateAt.END
        bodyView.text = body
        m3.styleText(bodyView, M3.Type.bodyMedium, offBody)

        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            // As wide as its two parts and no wider, so the word sits against the title. Where
            // there is not room for both it is the title that gives way.
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(titleView, LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ))
                if (badge != null) {
                    addView(TextView(context).apply {
                        text = badge
                        m3.styleText(this, M3.Type.labelSmall, m3.onTertiaryContainer)
                        maxLines = 1
                        background = GradientDrawable().apply {
                            this.shape = GradientDrawable.RECTANGLE
                            cornerRadius = m3.dpF(M3.Shape.full.toFloat())
                            setColor(m3.tertiaryContainer)
                        }
                        setPadding(m3.dp(M3.Space.xs), m3.dp(2), m3.dp(M3.Space.xs), m3.dp(2))
                    }, LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginStart = m3.dp(M3.Space.xs) })
                }
            }, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(bodyView, LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = m3.dp(2) })
        }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        addView(tick, LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = m3.dp(M3.Space.sm) })

        isClickable = true
        isFocusable = true
        m3.springPress(this, pressedScale = 0.97f)
        paint(0f)
    }

    /** Shows it as given or chosen, or as not. */
    fun setOn(value: Boolean, animate: Boolean) {
        on = value
        val moving = animate && !GuideMotion.still(context)
        icon.setOn(value, moving)
        tick.setOn(value, moving)
        ViewCompat.setStateDescription(this, if (value) states.first else states.second)
        toning?.cancel()
        toning = null
        val to = if (value) 1f else 0f
        if (!moving) {
            paint(to)
            return
        }
        toning = ValueAnimator.ofFloat(tone, to).apply {
            duration = M3.Motion.medium4
            interpolator = M3.Motion.emphasizedDecelerate
            addUpdateListener { paint(it.animatedValue as Float) }
            start()
        }
    }

    /** Dimmed and deaf to taps while what it asked for is still being answered. */
    fun setBusy(busy: Boolean) {
        isEnabled = !busy
        animate().alpha(if (busy) BUSY_ALPHA else 1f).setStartDelay(0L).setDuration(M3.Motion.short4).start()
    }

    private fun paint(value: Float) {
        tone = value
        plate.setColor(evaluator.evaluate(value, offFill, onFill) as Int)
        plate.setStroke(
            (m3.dpF(1f) * (1f + value)).roundToInt(), evaluator.evaluate(value, offEdge, onEdge) as Int
        )
        titleView.setTextColor(evaluator.evaluate(value, offTitle, onTitle) as Int)
        bodyView.setTextColor(evaluator.evaluate(value, offBody, onBody) as Int)
    }

    private companion object {
        const val BUSY_ALPHA = 0.55f
    }
}

/**
 * Holds the guide's page, and lets it be turned by a swipe as well as by the buttons.
 *
 * It is not a pager: there is one page in it, and the next is not built until the turn is made. A
 * drag sideways carries the page with the finger and fades it, and letting go far enough over, or
 * with a flick, hands the turn to [onTurn]. Anything less and the page goes back. A drag the way
 * no page lies is followed only a little, so it is felt to have been noticed.
 *
 * A page that scrolls up and down still does. Whichever way the finger is plainly going when it
 * first moves far enough to count is the way the whole gesture is taken.
 */
@SuppressLint("ViewConstructor")
internal class SwipeHost(context: Context) : FrameLayout(context) {

    /** The page a drag carries. */
    var page: View? = null

    /** Whether drags sideways are taken at all just now. */
    var takes: () -> Boolean = { true }

    /** Whether there is a page that way: 1 is on to the next, -1 back to the last. */
    var allowed: (direction: Int) -> Boolean = { false }

    /** Told to turn the page that way. The page is left where the finger let go of it. */
    var onTurn: (direction: Int) -> Unit = {}

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val flick = FLICK_DP * resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f

    /** Where the finger was when the page was at rest, so a drag starts from where the page is. */
    private var startX = 0f
    private var offset = 0f
    private var dragging = false

    /** False once this gesture has been given up, until the next finger comes down. */
    private var live = false
    private var tracker: VelocityTracker? = null

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(event)
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(event)
                if (!dragging) tryDrag(event)
            }
            // The gesture was something else's: a tap on a card, or the page scrolling.
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> end(turn = false)
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            // Only where nothing under the finger wanted it.
            MotionEvent.ACTION_DOWN -> begin(event)
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(event)
                if (!dragging) tryDrag(event)
                if (dragging) drag(event.x - startX)
            }
            MotionEvent.ACTION_UP -> {
                tracker?.addMovement(event)
                end(turn = true)
            }
            // A second finger lifting leaves the first where the page would jump to it.
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> end(turn = false)
        }
        return true
    }

    private fun begin(event: MotionEvent) {
        downX = event.x
        downY = event.y
        offset = 0f
        dragging = false
        live = true
        tracker?.recycle()
        tracker = VelocityTracker.obtain().also { it.addMovement(event) }
    }

    private fun tryDrag(event: MotionEvent) {
        if (!live || !takes()) return
        val dx = event.x - downX
        val dy = event.y - downY
        if (abs(dx) <= slop || abs(dx) < abs(dy) * SIDEWAYS) return
        dragging = true
        // A page caught on its way back is picked up from where it has got to.
        page?.animate()?.cancel()
        startX = event.x - (page?.translationX ?: 0f)
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    private fun drag(by: Float) {
        offset = by
        val view = page ?: return
        // With motion off the page stays put, and the swipe is judged when the finger lifts.
        if (GuideMotion.still(context)) return
        val shift = if (allowed(if (by < 0f) 1 else -1)) by else by * RESIST
        view.translationX = shift
        view.alpha = 1f - (abs(shift) / max(1, width)).coerceIn(0f, 1f) * FADE
    }

    private fun end(turn: Boolean) {
        val wasDragging = dragging
        dragging = false
        live = false
        var speed = 0f
        tracker?.let {
            if (wasDragging && turn) {
                it.computeCurrentVelocity(1000)
                speed = it.xVelocity
            }
            it.recycle()
        }
        tracker = null
        if (!wasDragging) return
        val direction = if (offset < 0f) 1 else -1
        val far = abs(offset) > width * FAR
        val flicked = abs(speed) > flick && (speed < 0f) == (offset < 0f) && abs(offset) > slop
        if (turn && offset != 0f && allowed(direction) && (far || flicked)) onTurn(direction) else settle()
    }

    /** Back to where it was. */
    private fun settle() {
        val view = page ?: return
        view.animate().cancel()
        if (GuideMotion.still(context)) {
            view.translationX = 0f
            view.alpha = 1f
            return
        }
        view.animate()
            .translationX(0f).alpha(1f)
            .setStartDelay(0L)
            .setDuration(M3.Motion.medium4)
            .setInterpolator(OvershootInterpolator(1.6f))
            .start()
    }

    private companion object {
        /** How much more sideways than up or down a drag has to be going to be taken as a swipe. */
        const val SIDEWAYS = 1.5f

        /** How far across the page has to be carried to turn, and how fast a flick turns it. */
        const val FAR = 0.22f
        const val FLICK_DP = 420f

        /** How much of a drag the wrong way is followed, and how far a carried page fades. */
        const val RESIST = 0.18f
        const val FADE = 0.7f
    }
}
