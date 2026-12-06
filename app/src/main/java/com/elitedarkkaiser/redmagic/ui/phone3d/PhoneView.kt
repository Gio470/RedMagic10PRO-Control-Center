package com.elitedarkkaiser.redmagic.ui.phone3d

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.util.Log
import android.view.MotionEvent
import android.view.TextureView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import com.elitedarkkaiser.redmagic.FanLedCycle
import com.elitedarkkaiser.redmagic.ui.MotionPrefs
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The phone, in 3D. It shows what [PhoneLive] says the real one is doing unless [scene] is told
 * otherwise. A finger turns it, two bring it nearer and push it aside, and a tap puts it back or,
 * if it has not been moved, steps through [views]. Drawing stops whenever it is off screen.
 */
@SuppressLint("ViewConstructor")
internal class PhoneView(
    context: Context,
    /** The views a tap steps through; the first is where it rests. */
    private val views: List<PhoneScene.Shot>,
) : TextureView(context), TextureView.SurfaceTextureListener, PhoneRenderer.Events {
    val scene = PhoneScene().apply { home = views.first() }

    /** Called once if the phone cannot draw it, after the view has hidden itself. */
    var whenFailed: (() -> Unit)? = null

    // Woken from whichever thread wrote to the hardware.
    @Volatile private var renderer: PhoneRenderer? = null
    private val wake = Runnable { renderer?.wake() }
    private val onScroll = ViewTreeObserver.OnScrollChangedListener { sync() }
    private val visible = Rect()
    private var seen = false

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val degreesPerPx = 0.45f / resources.displayMetrics.density
    private var tracker: VelocityTracker? = null

    /**
     * What the fingers on it are doing. LEFT is the one finger still down after two, which does
     * nothing until it sets off again, so that lifting two a moment apart does not spin the phone.
     */
    private enum class Hand { NONE, UNDECIDED, TURN, TWO, LEFT, PAGE }
    private var hand = Hand.NONE

    /** The finger that turns it, by pointer id. */
    private var finger = 0
    private var downX = 0f
    private var downY = 0f

    /** Whether the finger came down on a phone still turning, which stops it and is not a tap. */
    private var caught = false

    // The turning finger, or the middle of two and how far apart they are.
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f

    init {
        isOpaque = false
        surfaceTextureListener = this
        // Nothing shows until there is a frame to show. Not quite 0, so it is still drawn and given
        // the surface that frame goes to.
        alpha = 0.01f
        contentDescription = "3D model of the phone"
    }

    /** Draws again if it had gone still: call after changing [scene]. */
    fun refresh() {
        renderer?.wake()
    }

    // ---- Coming and going ----

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        PhoneLive.watch(wake)
        viewTreeObserver.addOnScrollChangedListener(onScroll)
    }

    override fun onDetachedFromWindow() {
        PhoneLive.unwatch(wake)
        viewTreeObserver.removeOnScrollChangedListener(onScroll)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        sync()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        sync()
    }

    /** Draws only while some of it can be seen. [force] says so again, to a renderer that is new. */
    private fun sync(force: Boolean = false) {
        val now = isAttachedToWindow && windowVisibility == VISIBLE && isShown && getGlobalVisibleRect(visible)
        if (now == seen && !force) return
        if (now && !seen) {
            // Whatever was changed while it was out of sight.
            scene.motion = MotionPrefs.effective(context)
            if (scene.fanLedOverride == null) {
                scene.cycleColors = FanLedCycle.colors(context)
                scene.cycleMs = FanLedCycle.speedMs(context)
            }
        }
        seen = now
        renderer?.setRunning(now)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        renderer?.close()
        renderer = PhoneRenderer(context, scene, surface, width, height, this)
        sync(force = true)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderer?.resize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        renderer?.close()
        renderer = null
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onFirstFrame() {
        if (scene.motion == MotionPrefs.Preset.OFF) alpha = 1f
        else animate().alpha(1f).setDuration(240).start()
    }

    override fun onFailed(error: Throwable) {
        Log.w("PhoneView", "The phone model cannot be drawn", error)
        renderer?.close()
        renderer = null
        visibility = GONE
        whenFailed?.invoke()
    }

    // ---- Touch ----

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                hand = Hand.UNDECIDED
                finger = event.getPointerId(0)
                downX = event.x
                downY = event.y
                caught = scene.halt()
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(event) }
                // Held until the drag shows which way it is going: straight up or down is the page's.
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (hand != Hand.PAGE) {
                // Two fingers bring it nearer and push it aside. Whatever one was doing stops.
                hand = Hand.TWO
                scene.grab()
                between(event, skip = -1)
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(event)
                when (hand) {
                    Hand.UNDECIDED -> {
                        val dx = abs(event.x - downX)
                        val dy = abs(event.y - downY)
                        if ((dx > slop && dx >= dy) || (dy > slop && !pageScrolls())) {
                            // Sideways first is a turn, and from there on it turns every way.
                            // So is up or down, on a page with nowhere to scroll to.
                            hand = Hand.TURN
                            lastX = event.x
                            lastY = event.y
                            scene.grab()
                        } else if (dy > slop) {
                            hand = Hand.PAGE
                            parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                    Hand.TURN -> {
                        val at = event.findPointerIndex(finger).coerceAtLeast(0)
                        val x = event.getX(at)
                        val y = event.getY(at)
                        tracker?.computeCurrentVelocity(1000)
                        scene.turn(
                            (x - lastX) * degreesPerPx, (y - lastY) * degreesPerPx,
                            (tracker?.getXVelocity(finger) ?: 0f) * degreesPerPx,
                            (tracker?.getYVelocity(finger) ?: 0f) * degreesPerPx,
                        )
                        lastX = x
                        lastY = y
                        renderer?.wake()
                    }
                    Hand.TWO -> if (event.pointerCount >= 2 && height > 0) {
                        val wasX = lastX
                        val wasY = lastY
                        val wasSpan = lastSpan
                        between(event, skip = -1)
                        // About where the fingers were, then on to where they are, which keeps
                        // what is under them under them.
                        if (wasSpan > slop && lastSpan > slop) {
                            scene.zoomBy(lastSpan / wasSpan, (wasX - width / 2f) / height, (height / 2f - wasY) / height)
                        }
                        scene.move((lastX - wasX) / height, (wasY - lastY) / height)
                        renderer?.wake()
                    }
                    Hand.LEFT -> {
                        val at = event.findPointerIndex(finger).coerceAtLeast(0)
                        if (hypot(event.getX(at) - downX, event.getY(at) - downY) > slop) {
                            hand = Hand.TURN
                            lastX = event.getX(at)
                            lastY = event.getY(at)
                            tracker?.clear()
                        }
                    }
                    else -> Unit
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (hand == Hand.TWO) {
                if (event.pointerCount > 2) {
                    between(event, skip = event.actionIndex)
                } else {
                    // The finger that is left can carry on, turning it.
                    val stay = if (event.actionIndex == 0) 1 else 0
                    hand = Hand.LEFT
                    finger = event.getPointerId(stay)
                    downX = event.getX(stay)
                    downY = event.getY(stay)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (hand == Hand.TURN || hand == Hand.TWO || hand == Hand.LEFT) {
                    scene.release()
                    renderer?.wake()
                } else if (hand == Hand.UNDECIDED && event.actionMasked == MotionEvent.ACTION_UP && !caught) {
                    performClick()
                }
                hand = Hand.NONE
                tracker?.recycle()
                tracker = null
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    /** Notes the middle of the first two fingers and how far apart they are, leaving out [skip]. */
    private fun between(event: MotionEvent, skip: Int) {
        var a = -1
        var b = -1
        for (i in 0 until event.pointerCount) {
            if (i == skip) continue
            if (a < 0) a = i else if (b < 0) b = i
        }
        if (b < 0) return
        lastX = (event.getX(a) + event.getX(b)) / 2f
        lastY = (event.getY(a) + event.getY(b)) / 2f
        lastSpan = hypot(event.getX(a) - event.getX(b), event.getY(a) - event.getY(b))
    }

    /** Whether anything this sits in has further to scroll, up or down. */
    private fun pageScrolls(): Boolean {
        var above = parent
        while (above is View) {
            if (above.canScrollVertically(1) || above.canScrollVertically(-1)) return true
            above = above.parent
        }
        return false
    }

    override fun performClick(): Boolean {
        super.performClick()
        scene.tap(views)
        renderer?.wake()
        return true
    }
}
