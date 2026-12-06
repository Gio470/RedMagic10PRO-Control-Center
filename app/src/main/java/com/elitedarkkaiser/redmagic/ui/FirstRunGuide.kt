package com.elitedarkkaiser.redmagic.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TypefaceSpan
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.elitedarkkaiser.redmagic.BuildConfig
import com.elitedarkkaiser.redmagic.R
import java.lang.ref.WeakReference
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The guide a new install opens on: what the app is, what using it means, what it needs to be
 * given, and a couple of things to choose, a page for each, before the app itself is shown.
 *
 * It comes before the app in the plain sense that the app is not built until it is finished.
 * Building it is what asks for root, and a root prompt over a screen that has not yet said what
 * the app is or why it wants root is the wrong way round.
 *
 * How it is laid out follows Iconify's onboarding: each page's title on a large Material shape,
 * more shapes scattered behind, a disclaimer in sections that has to be read to its end before it
 * can be agreed to, permissions as cards that are tapped, and Back and Next along the bottom with
 * the pages swiped between as well. The drawing, the wording and the pictures are this app's own,
 * and so is the moving: [ShapeField] is the backdrop and [TitleBadge] the title, and both change
 * from one page's shapes into the next's instead of being swapped for them.
 */
internal object FirstRunGuide {
    private const val PREFS = "first_run"

    /** Which edition of the guide this install has been through, or 0 for none. */
    private const val SEEN = "guide_seen"
    private const val ACCEPTED_AT = "disclaimer_accepted_at"

    /**
     * Goes up when the disclaimer comes to say something it did not say before, which puts the
     * guide in front of everyone once more: what was agreed to was the earlier wording.
     */
    private const val EDITION = 3

    /** Set for as long as a first-run guide is on screen, and so still set if the app died there. */
    private const val UP = "guide_up"

    /** How many times, since the guide was last finished, the app has died with it on screen. */
    private const val FALLS = "guide_falls"
    private const val MAX_FALLS = 2

    private const val WELCOME = 0
    private const val DISCLAIMER = 1
    private const val PERMISSIONS = 2
    private const val READY = 3
    private const val PAGES = 4

    /**
     * The page it is on. Kept here and not in the view, so that a screen rebuilt under it, for a
     * change of theme or of display size, opens it where it was.
     */
    private var page = 0

    /** Whether the disclaimer has been read to its end this time through. Kept for the same reason. */
    private var read = false

    /** Set while a guide opened from Settings is up, for the same reason. */
    private var replaying = false

    private var current: WeakReference<Overlay>? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** True until this edition of the guide has been gone through, on a new install or an old one. */
    fun pending(context: Context): Boolean = prefs(context).getInt(SEEN, 0) < EDITION

    /** The guide on [activity], if it has one that is on screen and has not been told to go. */
    private fun live(activity: Activity): Overlay? {
        val overlay = current?.get() ?: return null
        if (overlay.activity !== activity || overlay.leaving) return null
        if (overlay.parent == null) {
            // Taken off the screen by something other than itself. It is not coming back.
            overlay.retire()
            current = null
            return null
        }
        return overlay
    }

    /**
     * Opens the guide as all [activity] shows, for an install that has not been through it.
     * [fresh] is a launch, as against an Activity being put back, and starts from the first page.
     * [onFinished] runs when the last page's button is pressed, before the guide leaves, and is
     * where the app gets built. False if the guide could not be put up, which leaves the caller
     * to build the app there and then.
     */
    fun start(activity: ComponentActivity, fresh: Boolean, onFinished: () -> Unit): Boolean {
        if (live(activity) != null) return true
        if (fresh) {
            page = 0
            read = false
        }
        // An app that dies with the guide up comes back to the guide, and would die there again.
        // Twice, and the guide gets out of the way: the app opens without it, what went wrong is
        // in the crash log, and the guide is still in Settings for whoever wants to try it.
        val stored = prefs(activity)
        var falls = stored.getInt(FALLS, 0)
        if (stored.getBoolean(UP, false)) {
            falls += 1
            stored.edit().putInt(FALLS, falls).putBoolean(UP, false).apply()
        }
        if (falls >= MAX_FALLS) return false
        // The app's screen reads these where it is built, which has not happened yet.
        CardStyle.load(activity)
        return open(activity, replay = false, onFinished = onFinished)
    }

    /** The whole guide again from its first page, over the app. Settings asks for this. */
    fun replay(activity: ComponentActivity) {
        if (live(activity) != null) return
        page = 0
        read = false
        replaying = true
        if (!open(activity, replay = true, onFinished = {})) {
            replaying = false
            UiToast.error(activity, "Couldn't open the setup guide")
        }
    }

    /**
     * Puts a replayed guide back over an Activity that was rebuilt under it. [recreated] is false
     * for an ordinary launch, which starts with no guide whatever was up the last time.
     */
    fun restore(activity: ComponentActivity, recreated: Boolean) {
        if (!recreated) replaying = false
        if (!replaying || live(activity) != null) return
        if (!open(activity, replay = true, onFinished = {})) replaying = false
    }

    /** Draws the guide again in the colours and at the size now in force, if it is showing. */
    fun rebuild(activity: ComponentActivity) {
        val old = live(activity) ?: return
        old.retire()
        (old.parent as? ViewGroup)?.removeView(old)
        if (open(activity, old.replay, old.onFinished)) return
        // It was up and cannot be put back. Over the app that only closes it. On a first run
        // there is no app yet, so this is where the guide ends and the app gets built.
        if (old.replay) {
            replaying = false
        } else {
            prefs(activity).edit().putInt(SEEN, EDITION).apply()
            old.onFinished()
        }
    }

    /**
     * Builds a guide and puts it up. False, with what stopped it kept for a report, if it could
     * not be built: it stands between the user and the whole app, which is no place to fail shut.
     */
    private fun open(activity: ComponentActivity, replay: Boolean, onFinished: () -> Unit): Boolean =
        try {
            attach(activity, Overlay(activity, replay, onFinished))
            true
        } catch (e: Exception) {
            com.elitedarkkaiser.redmagic.CrashLog.note(activity, e)
            false
        }

    private fun attach(activity: ComponentActivity, overlay: Overlay) {
        val host = activity.findViewById<ViewGroup>(android.R.id.content)
        val params = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        // As the Activity's own content where it has none: that is what gives a view tree its
        // lifecycle, and the app's screen replaces it by the same call when the guide is done.
        if (host == null || host.childCount == 0) activity.setContentView(overlay, params)
        else host.addView(overlay, params)
        current = WeakReference(overlay)
    }

    /** The disclaimer: each heading, and the lines under it. */
    private val TERMS: List<Pair<String, List<String>>> = listOf(
        "Root access" to listOf(
            "This app changes hardware settings as root.",
            "Uninstalling does not undo them. Turn features off in the app first."
        ),
        "RedMagic 10 Pro only" to listOf(
            "Built for the RedMagic 10 Pro (NX789J).",
            "On other phones the Hardware and Software tabs stay locked."
        ),
        "Heat and battery" to listOf(
            "Higher performance modes run hotter and use more battery.",
            "A slower fan cools less. Watch the temperature."
        ),
        "No warranty" to listOf(
            "Use it at your own risk."
        )
    )

    @SuppressLint("ViewConstructor")
    private class Overlay(
        val activity: ComponentActivity,
        val replay: Boolean,
        val onFinished: () -> Unit
    ) : FrameLayout(activity) {

        private val m3 = M3(activity)
        private val backdrop = ShapeField(activity)
        private val scenes = badgeScenes()
        private val badge = TitleBadge(activity, scenes)
        private val dots = PageDots(activity, PAGES)
        private val pages = SwipeHost(activity)

        /** The title, the page and the buttons: everything but the backdrop. */
        private val column: LinearLayout
        private val backButton: Button =
            m3.button("Back", M3.ButtonKind.Text, M3.ButtonSize.Medium) { goBack() }
        private val nextButton: Button =
            m3.button(NEXT, M3.ButtonKind.Filled, M3.ButtonSize.Medium) { goNext() }
        private val nextInk = m3.onPrimary

        /** "Agree", with a check before it from the icon font where that could be loaded. */
        private val agree: CharSequence = run {
            val font = Icons.typeface(activity) ?: return@run AGREE
            SpannableString("${Icons.CHECK}  $AGREE").apply {
                setSpan(TypefaceSpan(font), 0, Icons.CHECK.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        private var shown: Page? = null

        /** Whether Back is to be seen, or null before that has been settled once. */
        private var backShown: Boolean? = null

        /** What the main button says, or is on its way to saying. */
        private var label = NEXT
        private var labelling: ValueAnimator? = null

        /** Set once it has been told to go, so that a second press of the button does nothing. */
        var leaving = false
            private set

        /** Set for a guide opened over the app, until it has started to fade in. */
        private var arriving = false

        private val backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // The back gesture has no button to make its sound for it.
                UiSounds.play(activity, UiSounds.Sound.TAB)
                UiHaptics.perform(this@Overlay, UiHaptics.Kind.NAV)
                goBack()
            }
        }

        init {
            setBackgroundColor(m3.surface)
            // Nothing under it is to be reached through it.
            isClickable = true
            isFocusable = true
            addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

            // A swipe turns the page as the buttons do, except on the disclaimer. That one is
            // left by its buttons only, so that agreeing is something done on purpose.
            pages.takes = { !leaving && page != DISCLAIMER }
            pages.allowed = { direction -> if (direction > 0) page < READY else page > 0 }
            pages.onTurn = { direction ->
                // A swipe has no button to make its sound for it either.
                UiSounds.play(activity, UiSounds.Sound.TAB)
                UiHaptics.perform(this, UiHaptics.Kind.NAV)
                show(page + direction, direction)
            }

            val metrics = resources.displayMetrics
            column = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                // The badge's spring carries it a little past its size, and past its own edges.
                clipChildren = false
                // A share of the screen for the badge, within reason at either end: enough to be
                // the first thing seen on a tall phone, and not all there is on one held
                // sideways.
                val band = (metrics.heightPixels * BADGE_SHARE).toInt()
                    .coerceIn(m3.dp(BADGE_MIN_DP), m3.dp(BADGE_MAX_DP))
                addView(badge, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, band).apply {
                    topMargin = m3.dp(M3.Space.xs)
                })
                addView(pages, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
                addView(bar(), LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
                ))
            }
            // A column and not the whole width, on a screen wide enough to tell the difference.
            addView(column, LayoutParams(
                min(metrics.widthPixels, m3.dp(MAX_WIDTH_DP)), LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL
            ))

            // The window runs edge to edge, so the bars' room is this view's to leave.
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                column.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }

            show(page.coerceIn(0, PAGES - 1), direction = 0)
            // Last, so that a guide that could not be built has left nothing behind it.
            activity.onBackPressedDispatcher.addCallback(activity, backCallback)

            // Over the app it arrives, where on a first run it is simply what is there. See
            // onAttachedToWindow for when.
            if (replay && !still()) {
                alpha = 0f
                arriving = true
            }
        }

        private fun still(): Boolean = GuideMotion.still(activity)

        /** Back at one end, the main button at the other, and where the guide has got to between. */
        private fun bar(): FrameLayout = FrameLayout(activity).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(m3.dp(M3.Space.lg), m3.dp(M3.Space.xs), m3.dp(M3.Space.lg), m3.dp(M3.Space.md))
            addView(dots, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER
            ))
            // A text button has room of its own round its word. Set out by that much, the word
            // and not the room lines up with the edge of the page.
            addView(backButton, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.CENTER_VERTICAL
            ).apply { marginStart = -m3.dp(M3.Metrics.textButtonPadding) })
            addView(nextButton, LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.END or Gravity.CENTER_VERTICAL
            ))
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> keepDotsClear() }
        }

        /**
         * The dots sit in the middle of the screen, whatever the buttons either side of them say.
         * Where the text is set large enough for a button to reach them, they are left out.
         */
        private fun keepDotsClear() {
            val gap = m3.dp(M3.Space.xs)
            val back = backShown == true && backButton.right + gap > dots.left
            val next = dots.right + gap > nextButton.left
            dots.visibility = if (back || next) View.INVISIBLE else View.VISIBLE
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            ViewCompat.requestApplyInsets(this)
            if (!leaving) backCallback.isEnabled = replay || page > 0
            if (arriving) {
                arriving = false
                // Its first frame is its slowest, with every shape still to be worked out. A fade
                // started before that frame is over is mostly skipped.
                whenSmooth {
                    if (leaving) return@whenSmooth
                    animate()
                        .alpha(1f)
                        .setStartDelay(0L)
                        .setDuration(ARRIVE_MS)
                        .setInterpolator(LinearInterpolator())
                        .start()
                }
            }
        }

        override fun onDetachedFromWindow() {
            // Off the screen, it has no business with the back button.
            backCallback.isEnabled = false
            super.onDetachedFromWindow()
        }

        @SuppressLint("ApplySharedPref")
        override fun onVisibilityAggregated(isVisible: Boolean) {
            super.onVisibilityAggregated(isVisible)
            // Whether a first-run guide is on screen, for the next launch to find if this one
            // dies there. Written at once and not when there is a moment for it: it is for the
            // launch after one in which there was no such moment. See [start].
            if (!replay && !leaving) prefs(activity).edit().putBoolean(UP, isVisible).commit()
        }

        /** Stops answering the back button. For a guide that is going, or being redrawn. */
        fun retire() {
            leaving = true
            backCallback.remove()
            if (!replay) prefs(activity).edit().putBoolean(UP, false).apply()
        }

        /**
         * Each page's title and the shape it is written on. The shapes are ones that look the same
         * after a part of a turn, since the badge turns them, and each is in a different one of
         * the theme's three container colours from the page before.
         */
        private fun badgeScenes(): List<BadgeScene> {
            val s = ExpressiveShapes
            return listOf(
                BadgeScene(s.cookie12, "Redmagic Control Center", "For the RedMagic 10 Pro",
                    m3.primaryContainer, m3.onPrimaryContainer, 1.9f, 1f),
                BadgeScene(s.softBurst, "Disclaimer", null,
                    m3.tertiaryContainer, m3.onTertiaryContainer, 1.75f, 0.9f),
                BadgeScene(s.sunny, "Permissions", null,
                    m3.secondaryContainer, m3.onSecondaryContainer, 1.85f, 0.92f),
                BadgeScene(s.clover8, "All set", null,
                    m3.primaryContainer, m3.onPrimaryContainer, 1.6f, 0.88f)
            )
        }

        // ---- Moving between pages ------------------------------------------------------------

        private fun goNext() {
            if (leaving) return
            when (page) {
                DISCLAIMER -> {
                    if (!read) {
                        // Not at the end of it yet. The button takes the reader on down instead
                        // of standing there doing nothing.
                        shown?.scroller?.let { it.smoothScrollBy(0, (it.height * NUDGE).toInt()) }
                        return
                    }
                    prefs(activity).edit().putLong(ACCEPTED_AT, System.currentTimeMillis()).apply()
                }
                READY -> {
                    finish()
                    return
                }
            }
            show(page + 1, direction = 1)
        }

        private fun goBack() {
            if (leaving) return
            if (page > 0) {
                show(page - 1, direction = -1)
            } else if (replay) {
                close()
            }
        }

        /** [direction] is 1 going on, -1 going back, and 0 for the page it opens on. */
        private fun show(index: Int, direction: Int) {
            // Not known until now: root may have been given on the page before.
            if (index == READY) {
                badge.retitle(READY, if (PermissionRows.rootGranted(activity)) "All set" else "Almost there", null)
            }
            val incoming = try {
                build(index)
            } catch (e: Exception) {
                // The page it opens on is for whoever is opening it: there is no guide yet.
                if (direction == 0) throw e
                // Any other, and the guide ends here, as it does when it cannot be built at all.
                com.elitedarkkaiser.redmagic.CrashLog.note(activity, e)
                UiToast.error(activity, "Couldn't show that page")
                finish()
                return
            }
            page = index
            val outgoing = shown
            shown = incoming
            // Any page from before the last one has had its time to leave.
            for (at in pages.childCount - 1 downTo 0) {
                val child = pages.getChildAt(at)
                if (child !== outgoing?.view) pages.removeView(child)
            }
            pages.addView(incoming.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            pages.page = incoming.view

            val animate = direction != 0
            badge.setScene(index, animate)
            backdrop.setPage(index, animate)
            dots.setPage(index, animate)
            updateButtons(animate)
            // The first page of a first run has nothing behind it to go back to, so there the
            // button is left to do what it does everywhere: leave the app.
            backCallback.isEnabled = replay || index > 0

            if (still()) {
                outgoing?.let { pages.removeView(it.view) }
                return
            }
            val shift = m3.dpF(SLIDE_DP) * (if (direction == 0) 1 else direction)
            if (outgoing != null) {
                val old = outgoing.view
                old.animate().cancel()
                // On from wherever a swipe left it, and not back to a set place first. It fades
                // at an even pace and is gone before the next page has arrived: held back and
                // then dropped, it looked cut off.
                old.animate()
                    .translationX(old.translationX - shift * PAGE_OUT_DRIFT).alpha(0f)
                    .setStartDelay(0L)
                    .setDuration(PAGE_OUT_MS)
                    .setInterpolator(LinearInterpolator())
                    .withEndAction { pages.removeView(old) }
                    .start()
            }
            // Each piece of the page arrives a moment after the one above it.
            incoming.pieces.forEachIndexed { order, piece ->
                piece.alpha = 0f
                piece.translationX = if (animate) shift else 0f
                piece.translationY = if (animate) 0f else m3.dpF(RISE_DP)
                piece.animate()
                    .alpha(1f).translationX(0f).translationY(0f)
                    .setStartDelay(ARRIVE_AFTER_MS + order * STAGGER_MS)
                    .setDuration(M3.Motion.medium4)
                    .setInterpolator(M3.Motion.emphasizedDecelerate)
                    .start()
            }
        }

        // ---- The buttons ---------------------------------------------------------------------

        private fun updateButtons(animate: Boolean) {
            setBackShown(replay || page > 0, animate)
            backButton.text = if (page == 0) "Close" else "Back"
            setNextLabel(
                when (page) {
                    DISCLAIMER -> agree
                    READY -> if (replay) "Done" else "Get started"
                    else -> NEXT
                },
                animate
            )
            // Agreeing waits for the disclaimer to have been read to its end.
            val held = page == DISCLAIMER && !read
            val strength = if (held) M3.Metrics.disabledAlpha else 1f
            nextButton.animate().cancel()
            if (animate && !still()) {
                nextButton.animate().alpha(strength).setStartDelay(0L).setDuration(M3.Motion.short4).start()
            } else {
                nextButton.alpha = strength
            }
            // The check is a character from the icon font, and reads aloud as nothing useful.
            nextButton.contentDescription = when {
                held -> "$AGREE. Scroll to the end first."
                page == DISCLAIMER -> AGREE
                else -> null
            }
        }

        /** Back is not there on the page there is no going back from, and pops in after it. */
        private fun setBackShown(show: Boolean, animate: Boolean) {
            if (backShown == show) return
            val first = backShown == null
            backShown = show
            backButton.animate().cancel()
            if (first || !animate || still()) {
                backButton.visibility = if (show) View.VISIBLE else View.INVISIBLE
                backButton.alpha = 1f
                backButton.scaleX = 1f
                backButton.scaleY = 1f
                return
            }
            if (show) {
                backButton.visibility = View.VISIBLE
                backButton.alpha = 0f
                backButton.scaleX = BACK_FROM
                backButton.scaleY = BACK_FROM
                backButton.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(0L)
                    .setDuration(M3.Motion.medium4)
                    .setInterpolator(OvershootInterpolator(BACK_BOUNCE))
                    .start()
            } else {
                backButton.animate()
                    .alpha(0f).scaleX(BACK_FROM).scaleY(BACK_FROM)
                    .setStartDelay(0L)
                    .setDuration(M3.Motion.short4)
                    .setInterpolator(M3.Motion.emphasizedAccelerate)
                    .withEndAction { backButton.visibility = View.INVISIBLE }
                    .start()
            }
        }

        /**
         * Changes what the main button says. The button does not jump to the new word's width: it
         * goes there, and the words change over while it is the wider of its two sizes, the old
         * ones fading out and the new ones in, so neither is ever cut short by it.
         */
        private fun setNextLabel(to: CharSequence, animate: Boolean) {
            val wanted = to.toString()
            if (wanted == label) return
            label = wanted
            // One still on its way ends at once, as what it was changing into.
            labelling?.cancel()
            labelling = null
            val params = nextButton.layoutParams
            if (!animate || still() || params == null || !nextButton.isLaidOut || nextButton.width == 0) {
                nextButton.text = to
                nextButton.setTextColor(nextInk)
                if (params != null) {
                    params.width = LayoutParams.WRAP_CONTENT
                    nextButton.layoutParams = params
                }
                return
            }
            val from = nextButton.width
            val natural = ceil(Layout.getDesiredWidth(to, nextButton.paint)).toInt() +
                nextButton.paddingLeft + nextButton.paddingRight
            val goal = max(natural, nextButton.minimumWidth)
            val grows = goal > from
            val swapAt = if (grows) LABEL_GROWN else LABEL_FADED
            var swapped = false
            params.width = from
            nextButton.layoutParams = params
            labelling = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = LABEL_MS
                interpolator = LinearInterpolator()
                addUpdateListener { animator ->
                    val f = animator.animatedValue as Float
                    // Growing, it gets there before the words change. Shrinking, it waits for them.
                    val along = if (grows) f / swapAt else (f - swapAt) / (1f - swapAt)
                    val eased = M3.Motion.emphasized.getInterpolation(along.coerceIn(0f, 1f))
                    params.width = (from + (goal - from) * eased).roundToInt()
                    nextButton.layoutParams = params
                    if (!swapped && f >= swapAt) {
                        swapped = true
                        nextButton.text = to
                    }
                    val strength = if (swapped) (f - swapAt) / LABEL_IN else 1f - f / LABEL_FADED
                    nextButton.setTextColor(
                        ColorUtils.setAlphaComponent(nextInk, (255 * strength.coerceIn(0f, 1f)).toInt())
                    )
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        // Run out or cut short, it ends as what it was changing into.
                        nextButton.text = to
                        nextButton.setTextColor(nextInk)
                        params.width = LayoutParams.WRAP_CONTENT
                        nextButton.layoutParams = params
                    }
                })
                start()
            }
        }

        // ---- Leaving --------------------------------------------------------------------------

        private fun finish() {
            if (leaving) return
            retire()
            prefs(activity).edit().putInt(SEEN, EDITION).putInt(FALLS, 0).apply()
            page = 0
            read = false
            if (replay) replaying = false
            current = null
            if (replay) {
                // The app is already there under it.
                farewell()
                return
            }
            // A first run still has the whole app to build, and the screen stops while it does.
            // So the page goes first, while frames are still coming. The app is built behind the
            // backdrop, which is standing still by then, and the backdrop fades off the app once
            // the app is drawing.
            val build = Runnable {
                if (activity.isDestroyed) return@Runnable
                column.visibility = View.INVISIBLE
                hold(this)
                onFinished()
                // Building the app's screen puts it where this was. Back on top of it, to go.
                if (parent == null) {
                    activity.findViewById<ViewGroup>(android.R.id.content)?.addView(
                        this, ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                } else {
                    bringToFront()
                }
                whenSmooth { farewell() }
            }
            if (still()) {
                post(build)
                return
            }
            column.animate().cancel()
            column.animate()
                .alpha(0f)
                .setStartDelay(0L)
                .setDuration(CLEAR_MS)
                .setInterpolator(LinearInterpolator())
                .start()
            postDelayed(build, CLEAR_MS + CLEAR_SLACK_MS)
        }

        private fun close() {
            retire()
            replaying = false
            current = null
            leave()
        }

        /** The sound of it being done, and then it goes. */
        private fun farewell() {
            UiSounds.play(activity, UiSounds.Sound.SUCCESS)
            UiHaptics.perform(this, UiHaptics.Kind.CONFIRM)
            leave()
        }

        /** Fades off whatever is under it, at an even pace, and is gone. */
        private fun leave() {
            val remove = Runnable { (parent as? ViewGroup)?.removeView(this) }
            if (parent == null || still()) {
                remove.run()
                return
            }
            // Nothing in it moves from here on, so it is faded as the one picture it has become.
            hold(this)
            animate().cancel()
            animate()
                .alpha(0f).scaleX(LEAVE_SCALE).scaleY(LEAVE_SCALE)
                .setStartDelay(0L)
                .setDuration(LEAVE_MS)
                .setInterpolator(LinearInterpolator())
                .withLayer()
                .withEndAction(remove)
                .start()
            // A fade that is cut short does not run what was to follow it. Nothing should be
            // left over the app, unseen and taking its touches.
            postDelayed(remove, LEAVE_MS + LEAVE_SLACK_MS)
        }

        /** Stops every picture in [view] from asking for another frame of itself. */
        private fun hold(view: View) {
            if (view is GuideArt) view.held = true
            if (view is ViewGroup) for (at in 0 until view.childCount) hold(view.getChildAt(at))
        }

        /**
         * Runs [then] once frames are coming at their usual pace, or after [SETTLE_MAX_MS] if they
         * never do. A fade started while the screen under it is being laid out and drawn for the
         * first time loses its beginning to that, and what is seen is a cut.
         */
        private fun whenSmooth(then: () -> Unit) {
            val choreographer = Choreographer.getInstance()
            val began = SystemClock.uptimeMillis()
            var last = 0L
            var quick = 0
            choreographer.postFrameCallback(object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (last != 0L && frameTimeNanos - last <= SMOOTH_NANOS) quick++ else quick = 0
                    last = frameTimeNanos
                    val waited = SystemClock.uptimeMillis() - began
                    if (quick >= SMOOTH_FRAMES || waited >= SETTLE_MAX_MS || !isAttachedToWindow) {
                        then()
                    } else {
                        choreographer.postFrameCallback(this)
                    }
                }
            })
        }

        // ---- The pages ------------------------------------------------------------------------

        /** A page, the parts of it that arrive one after another, and what it scrolls in. */
        private class Page(val view: View, val pieces: List<View>, val scroller: NestedScrollView)

        private fun build(index: Int): Page {
            val content = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(m3.dp(M3.Space.md), m3.dp(M3.Space.xs), m3.dp(M3.Space.md), m3.dp(M3.Space.lg))
            }
            val scroller = NestedScrollView(activity).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                // What runs off either end fades out there, and so says that there is more. It
                // fades to nothing and not to a colour, with the backdrop showing through it.
                isVerticalFadingEdgeEnabled = true
                setFadingEdgeLength(m3.dp(FADE_DP))
                // Read out as a new screen, which to someone not looking at it is what it is.
                accessibilityPaneTitle = scenes[index].title
                addView(content, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
            val pieces = when (index) {
                WELCOME -> welcome(content)
                DISCLAIMER -> disclaimer(content, scroller)
                PERMISSIONS -> permissions(content)
                else -> ready(content)
            }
            return Page(scroller, pieces, scroller)
        }

        private fun lead(text: String): TextView = TextView(activity).apply {
            this.text = text
            m3.styleText(this, M3.Type.bodyLarge, m3.onSurfaceVariant)
            gravity = Gravity.CENTER
            setPadding(m3.dp(M3.Space.xs), m3.dp(M3.Space.xs), m3.dp(M3.Space.xs), m3.dp(M3.Space.sm))
        }

        private fun wide() = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )

        /** The children of [content] as they stand, each a piece of the page. */
        private fun pieces(content: LinearLayout): List<View> =
            (0 until content.childCount).map { content.getChildAt(it) }

        private fun welcome(content: LinearLayout): List<View> {
            // The app's own mark, as the launcher draws it for a themed icon.
            val mark = runCatching {
                activity.getDrawable(R.mipmap.ic_launcher_monochrome)?.mutate()
            }.getOrNull()
            // Whatever height the words under it leave over, on a screen with any to spare.
            content.addView(FeatureOrbit(activity, mark), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            content.addView(lead("Control the fan, LEDs, shoulder triggers and performance modes."), wide())
            content.addView(TextView(activity).apply {
                text = "Version ${BuildConfig.VERSION_NAME}"
                m3.styleText(this, M3.Type.labelMedium, m3.onSurfaceVariant)
                gravity = Gravity.CENTER
            }, wide())
            return pieces(content)
        }

        private fun disclaimer(content: LinearLayout, scroller: NestedScrollView): List<View> {
            content.addView(TextView(activity).apply {
                text = "Scroll to the end to agree."
                m3.styleText(this, M3.Type.labelLarge, m3.onSurfaceVariant)
                gravity = Gravity.CENTER
            }, wide())
            for ((heading, lines) in TERMS) content.addView(section(heading, lines), wide())

            // Agreeing is held until the last of it has been on screen. That is looked for
            // whenever the list moves, and whenever it is laid out, since on a tall enough
            // screen the last of it is there from the start.
            fun look() {
                if (read || shown?.scroller !== scroller || scroller.height == 0) return
                val list = scroller.getChildAt(0) ?: return
                val below = list.bottom - (scroller.scrollY + scroller.height - scroller.paddingBottom)
                if (below > m3.dp(END_SLACK_DP)) return
                read = true
                UiHaptics.perform(nextButton, UiHaptics.Kind.TICK)
                updateButtons(animate = true)
            }
            scroller.setOnScrollChangeListener(
                NestedScrollView.OnScrollChangeListener { _, _, _, _, _ -> look() }
            )
            scroller.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> look() }
            return pieces(content)
        }

        /** A heading in the theme's colour, and under it its lines, each behind a small ring. */
        private fun section(heading: String, lines: List<String>): LinearLayout =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, m3.dp(M3.Space.lg), 0, 0)
                addView(TextView(activity).apply {
                    text = heading
                    m3.styleText(this, M3.Type.titleLarge, m3.primary)
                    isAccessibilityHeading = true
                })
                for (line in lines) {
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, m3.dp(M3.Space.xs), 0, 0)
                        addView(View(activity).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(Color.TRANSPARENT)
                                setStroke(m3.dp(2), m3.primary)
                            }
                            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                        }, LinearLayout.LayoutParams(m3.dp(RING_DP), m3.dp(RING_DP)).apply {
                            // Down to the middle of the first line of what it stands beside.
                            topMargin = m3.dp(5)
                            marginEnd = m3.dp(M3.Space.sm)
                        })
                        addView(TextView(activity).apply {
                            text = line
                            m3.styleText(this, M3.Type.bodyMedium, m3.onSurface)
                        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    })
                }
            }

        private fun permissions(content: LinearLayout): List<View> {
            val words = lead("Tap a card to grant it. Only root is required.")
            content.addView(words, wide())
            val cards = PermissionRows.cards(activity, m3)
            content.addView(cards, wide())
            // The cards arrive one at a time, and not as the block they are laid out in.
            return listOf<View>(words) + pieces(cards)
        }

        private fun ready(content: LinearLayout): List<View> {
            content.addView(lead(
                if (PermissionRows.rootGranted(activity)) {
                    "Turn on anything else you want. You can change these later in Settings."
                } else {
                    "Root wasn't granted, so the Hardware and Software tabs are locked for now."
                }
            ), wide())

            val sounds = GuideCard(
                activity, m3, "Sounds",
                "Sounds for taps, switches and navigation.",
                Icons.SOUND_MODE, CardShape.SUNNY, true, null
            )
            sounds.setOn(UiSounds.enabled(activity), animate = false)
            sounds.setOnClickListener {
                val on = !sounds.on
                // Switched before its own sound is asked for: turning them on is heard, and
                // turning them off is not.
                UiSounds.setEnabled(activity, on)
                sounds.setOn(on, animate = true)
                UiSounds.play(activity, UiSounds.Sound.SWITCH_ON)
                UiHaptics.perform(sounds, if (on) UiHaptics.Kind.TOGGLE_ON else UiHaptics.Kind.TOGGLE_OFF)
            }
            content.addView(sounds, wide())

            content.addView(pageNote(activity,
                "Reopen this guide from Settings > Setup guide.", Icons.GUIDE), wide())
            return pieces(content)
        }

        private companion object {
            const val NEXT = "Next"
            const val AGREE = "Agree"

            /** The widest the guide's column gets. */
            const val MAX_WIDTH_DP = 560

            /** How much of the screen's height the badge is given, and the least and most. */
            const val BADGE_SHARE = 0.22f
            const val BADGE_MIN_DP = 108
            const val BADGE_MAX_DP = 200

            /** How far a page comes in from, and how far the first page rises. */
            const val SLIDE_DP = 56f
            const val RISE_DP = 20f

            /**
             * How long the page being left takes to fade, and how much of the way a new page
             * comes in from it drifts as it does. A page starts arriving [ARRIVE_AFTER_MS] after
             * the last starts leaving, a piece at a time.
             */
            const val PAGE_OUT_MS = 180L
            const val PAGE_OUT_DRIFT = 0.6f
            const val ARRIVE_AFTER_MS = 140L
            const val STAGGER_MS = 45L

            /** How far down a page's ends fade, and the ring in front of each line of the disclaimer. */
            const val FADE_DP = 72
            const val RING_DP = 10

            /** How near its end counts as the disclaimer read, and how far the held button scrolls it. */
            const val END_SLACK_DP = 24
            const val NUDGE = 0.8f

            /** Back arrives from this size, and this far past its own before settling. */
            const val BACK_FROM = 0.6f
            const val BACK_BOUNCE = 2.5f

            /**
             * The main button changing what it says: how long it takes, how far through the old
             * words are gone, how far through a growing button is grown, and how long the new
             * words take to arrive, each of the last three as a part of the whole.
             */
            const val LABEL_MS = 380L
            const val LABEL_FADED = 0.25f
            const val LABEL_GROWN = 0.55f
            const val LABEL_IN = 0.3f

            /**
             * The guide going: how long the page takes to fade off the backdrop before the app is
             * built, how long the backdrop then takes to fade off the app, the size it drifts out
             * to as it does, and how long a guide opened from Settings takes to fade in.
             */
            const val CLEAR_MS = 200L
            const val CLEAR_SLACK_MS = 20L
            const val LEAVE_MS = 450L
            const val LEAVE_SLACK_MS = 400L
            const val LEAVE_SCALE = 1.04f
            const val ARRIVE_MS = 300L

            /**
             * What counts as frames coming at their usual pace: this many in a row no further
             * apart than this, which allows one to be dropped at 60 a second. And how long is
             * waited for that before going ahead without it.
             */
            const val SMOOTH_NANOS = 34_000_000L
            const val SMOOTH_FRAMES = 4
            const val SETTLE_MAX_MS = 1200L
        }
    }
}
