package com.elitedarkkaiser.redmagic.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.elitedarkkaiser.redmagic.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Compact tasks in a drawer docked to the bottom edge, after Morphe Manager's (see [DrawerLayer]);
 * longer settings still use PageHost. A title with a round close button, the content, and its
 * actions pinned along the bottom.
 */
internal object CardDrawer {
    private val stacks = WeakHashMap<Activity, DrawerStack>()
    private val softInputModes = WeakHashMap<Activity, Int>()

    /** A flick down this fast, in dp/s, closes a drawer however little it has moved. */
    private const val DISMISS_VELOCITY = 600f

    internal fun attach(activity: Activity, stack: DrawerStack) {
        stacks[activity] = stack
    }

    internal fun detach(activity: Activity, stack: DrawerStack) {
        if (stacks[activity] === stack) stacks.remove(activity)
        stack.entries.toList().forEach { it.panel.dismiss() }
    }

    fun show(activity: Activity, content: View, cancelable: Boolean): Panel {
        val stack = stacks[activity]
        if (stack != null && !activity.isFinishing && !activity.isDestroyed) {
            return showDocked(activity, stack, content, cancelable)
        }
        return showSheet(activity, content, cancelable)
    }

    /** Drawn by the activity's [DrawerLayer], in the activity's own window, over the glass bar. */
    private fun showDocked(activity: Activity, stack: DrawerStack, content: View, cancelable: Boolean): Panel {
        val m3 = M3(activity)
        var entry: DrawerStack.Entry? = null
        val panel = Panel(cancelable) {
            entry?.let { open ->
                dropKeyboard(activity, open.view)
                stack.hide(open)
            }
            if (stack.entries.none { it.panel.isShowing }) restoreSoftInput(activity)
        }
        val shell = buildContent(activity, content, cancelable, share = 1f) { panel.cancel() }
        val docked = DrawerStack.Entry(shell, panel, m3.surface, edgeColor(m3), MotionPrefs.effective(activity))
        entry = docked
        if (cancelable) {
            val flick = m3.dpF(DISMISS_VELOCITY)
            shell.drag = object : DrawerColumn.Drag {
                override fun by(dy: Float) = docked.dragBy(dy)
                override fun release(velocity: Float) = docked.release(velocity, flick)
            }
        }
        resizeForKeyboard(activity)
        stack.show(docked)
        return panel
    }

    /** For a screen without the glass scaffold: the same drawer in a bottom sheet window. */
    private fun showSheet(activity: Activity, content: View, cancelable: Boolean): Panel {
        val m3 = M3(activity)
        val dialog = BottomSheetDialog(activity, R.style.ThemeOverlay_RedMagic_CardDrawer)
        val panel = Panel(cancelable) { dialog.dismiss() }
        if (activity.isFinishing || activity.isDestroyed) {
            panel.dismiss()
            return panel
        }
        dialog.setOwnerActivity(activity)
        dialog.setCancelable(cancelable)
        dialog.setCanceledOnTouchOutside(cancelable)
        dialog.setOnCancelListener { panel.cancel() }
        val owner = activity as? LifecycleOwner
        val lifecycle = object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) { panel.dismiss() }
        }
        owner?.lifecycle?.addObserver(lifecycle)
        dialog.setOnDismissListener {
            owner?.lifecycle?.removeObserver(lifecycle)
            panel.dismiss()
        }

        val shell = buildContent(activity, content, cancelable) { panel.cancel() }
        val radius = m3.dpF(M3.Shape.extraLarge.toFloat())
        shell.background = dockedSurface(m3, radius)
        shell.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                // Rounded at the top only: the bottom corners are pushed off the screen.
                outline.setRoundRect(0, 0, view.width, view.height + radius.toInt(), radius)
            }
        }
        shell.clipToOutline = true
        val base = shell.paddingBottom
        // The surface runs under the navigation bar and the keyboard; the content stays above them.
        ViewCompat.setOnApplyWindowInsetsListener(shell) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, 0, bars.right, base + maxOf(bars.bottom, keyboard.bottom))
            insets
        }
        dialog.setContentView(shell)
        dialog.behavior.apply {
            isDraggable = cancelable
            isHideable = cancelable
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        dialog.window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            window.navigationBarColor = Color.TRANSPARENT
            window.statusBarColor = Color.TRANSPARENT
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightNavigationBars = ColorUtils.calculateLuminance(m3.surface) > 0.5
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (!ViewCompat.getRootWindowInsets(activity.window.decorView)
                    .let { it?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: false }) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
            }
        }
        dialog.show()
        dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)?.apply {
            // Behavior installs its themed shape during the first layout. Clear it afterwards
            // too, or a second differently colored sheet shows round the drawer's own.
            fun clearSheetSurface() {
                backgroundTintList = null
                background = ColorDrawable(Color.TRANSPARENT)
                elevation = 0f
            }
            clearSheetSurface()
            doOnLayout { clearSheetSurface() }
        }
        ViewCompat.requestApplyInsets(shell)
        return panel
    }

    /**
     * The inside of a drawer: the handle, the title lifted out of [body] with a close button beside
     * it, [body] scrolling in the middle, and its row of actions pinned under it. [share] is how much
     * of the height it is given it may take.
     */
    internal fun buildContent(
        activity: Activity,
        body: View,
        cancelable: Boolean,
        share: Float = 0.85f,
        close: () -> Unit
    ): DrawerColumn {
        val m3 = M3(activity)
        val title = PageHost.hoistTitle(body)
        val actions = (body as? LinearLayout)?.let { column ->
            column.getChildAt(column.childCount - 1)?.takeIf { it.tag === M3Dialog.ActionRow }
                ?.also { column.removeView(it) }
        }
        body.setPadding(body.paddingLeft, body.paddingTop, body.paddingRight, m3.dp(12))
        return DrawerColumn(activity, share).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, m3.dp(4))
            // Says it can be drawn down. Kept, unseen, on one that cannot, so the title sits as low.
            addView(FrameLayout(activity).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                setPadding(0, m3.dp(8), 0, 0)
                addView(View(activity).apply {
                    background = m3.surfaceShape(ColorUtils.setAlphaComponent(m3.onSurface, 102), M3.Shape.full)
                    visibility = if (cancelable) View.VISIBLE else View.INVISIBLE
                }, FrameLayout.LayoutParams(m3.dp(32), m3.dp(4), Gravity.CENTER_HORIZONTAL))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (title != null || cancelable) {
                addView(header(activity, m3, title, cancelable, close), LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val scroll = M3Dialog.scroll(activity, body).apply { isFillViewport = false }
            scroller = scroll
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            actions?.let { row ->
                row.setPadding(m3.dp(16), 0, m3.dp(16), m3.dp(8))
                addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
    }

    /** The title at the start and a round close button at the end. */
    private fun header(activity: Activity, m3: M3, title: String?, cancelable: Boolean, close: () -> Unit): View =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(m3.dp(16), m3.dp(12), m3.dp(16), m3.dp(12))
            addView(TextView(activity).apply {
                text = title.orEmpty()
                m3.styleText(this, M3.Type.titleLarge, m3.onSurface, bold = true)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                isAccessibilityHeading = title != null
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (cancelable) {
                val dark = isDark(m3)
                addView(FrameLayout(activity).apply {
                    background = m3.filled(
                        ColorUtils.setAlphaComponent(m3.surfaceVariant, if (dark) 89 else 153),
                        M3.Shape.full, m3.onSurface
                    )
                    contentDescription = "Close"
                    accessibilityDelegate = object : View.AccessibilityDelegate() {
                        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                            super.onInitializeAccessibilityNodeInfo(host, info)
                            info.className = Button::class.java.name
                        }
                    }
                    setOnClickListener { close() }
                    addView(TextView(activity).apply {
                        text = Icons.XMARK
                        m3.styleGlyph(this, 16f, m3.onSurface)
                        gravity = Gravity.CENTER
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                }, LinearLayout.LayoutParams(m3.dp(40), m3.dp(40)).apply { marginStart = m3.dp(8) })
            }
        }

    private fun isDark(m3: M3) = ColorUtils.calculateLuminance(m3.surface) < 0.5

    /** The outline round the top and sides, fainter on a dark theme. */
    private fun edgeColor(m3: M3) = ColorUtils.setAlphaComponent(m3.outline, if (isDark(m3)) 102 else 153)

    /** The surface for [showSheet]: rounded at the top, its edge round the top and sides only. */
    private fun dockedSurface(m3: M3, radius: Float): Drawable {
        val stroke = maxOf(1, m3.dp(1))
        val shape = GradientDrawable().apply {
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            setColor(m3.surface)
            setStroke(stroke, edgeColor(m3))
        }
        return LayerDrawable(arrayOf(shape)).apply { setLayerInset(0, 0, 0, 0, -stroke) }
    }

    /** The activity has to resize for the keyboard while a drawer is up, or it would cover a name field. */
    private fun resizeForKeyboard(activity: Activity) {
        if (softInputModes.containsKey(activity)) return
        val window = activity.window
        val mode = window.attributes.softInputMode
        softInputModes[activity] = mode
        window.setSoftInputMode(
            (mode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
    }

    private fun restoreSoftInput(activity: Activity) {
        val mode = softInputModes.remove(activity) ?: return
        activity.window.setSoftInputMode(mode)
    }

    /** A drawer in the activity's own window does not take the keyboard with it when it closes. */
    private fun dropKeyboard(activity: Activity, view: View) {
        val focused = view.findFocus() ?: return
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(focused.windowToken, 0)
        focused.clearFocus()
    }

    /**
     * Wraps short forms and keeps room above tall drawers and the keyboard. Where it has a [drag], a
     * vertical drag on it draws the drawer down: from the handle and title, or from the content
     * when that is scrolled to the top and the drag goes down.
     */
    internal class DrawerColumn(activity: Activity, private val share: Float = 0.85f) : LinearLayout(activity) {
        interface Drag {
            fun by(dy: Float)
            fun release(velocity: Float)
        }

        var drag: Drag? = null
        internal var scroller: View? = null
        private val slop = ViewConfiguration.get(activity).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var lastY = 0f
        private var dragging = false
        private var tracker: VelocityTracker? = null

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val available = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED)
                resources.displayMetrics.heightPixels else MeasureSpec.getSize(heightMeasureSpec)
            super.onMeasure(widthMeasureSpec,
                MeasureSpec.makeMeasureSpec((available * share).toInt(), MeasureSpec.AT_MOST))
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (drag == null) return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> start(event)
                MotionEvent.ACTION_MOVE -> {
                    track(event)
                    val dy = event.rawY - downY
                    if (dy > slop && dy > abs(event.rawX - downX) && scroller?.canScrollVertically(-1) != true) {
                        begin(event)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finish()
            }
            return dragging
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val drag = drag ?: return true
            when (event.actionMasked) {
                // Nothing under the finger took it: the handle, the title, or a gap.
                MotionEvent.ACTION_DOWN -> start(event)
                MotionEvent.ACTION_MOVE -> {
                    track(event)
                    if (!dragging) {
                        val dy = abs(event.rawY - downY)
                        if (dy > slop && dy > abs(event.rawX - downX)) begin(event)
                    } else {
                        drag.by(event.rawY - lastY)
                        lastY = event.rawY
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        track(event)
                        val velocity = tracker?.let { it.computeCurrentVelocity(1000); it.yVelocity } ?: 0f
                        drag.release(velocity)
                    }
                    finish()
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) drag.release(0f)
                    finish()
                }
            }
            return true
        }

        private fun start(event: MotionEvent) {
            finish()
            downX = event.rawX
            downY = event.rawY
            lastY = downY
            tracker = VelocityTracker.obtain()
            track(event)
        }

        private fun begin(event: MotionEvent) {
            dragging = true
            lastY = event.rawY
            parent?.requestDisallowInterceptTouchEvent(true)
        }

        // In screen terms: the drawer moves under the finger, so its own coordinates would too.
        private fun track(event: MotionEvent) {
            val tracker = tracker ?: return
            val screen = MotionEvent.obtain(event)
            screen.setLocation(event.rawX, event.rawY)
            tracker.addMovement(screen)
            screen.recycle()
        }

        private fun finish() {
            dragging = false
            tracker?.recycle()
            tracker = null
        }
    }
}
