package com.elitedarkkaiser.redmagic.ui

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.elitedarkkaiser.redmagic.PerfTweaks
import com.elitedarkkaiser.redmagic.PerfTweaksPrefs
import com.google.android.material.materialswitch.MaterialSwitch

/** Cache Cleaner and GMS Optimizer, opened from the Software tab. */
object PerfTweaksUi {

    private const val PREFS = "perf_mods"
    private const val KEY_LAST_CLEAN = "last_clean_at"

    private const val GMS_SUPPORTING = "Stop Google Play Services running in the background"

    fun show(activity: Activity) {
        val m3 = M3(activity)
        val context: Context = activity

        val gmsSupporting = TextView(context)
        val gmsNote = pageNote(context, gmsStatus(context))
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(M3Dialog.header(context, "Optimization", glyph = Icons.PERF))
            addView(cleanerCard(context, m3))
            addView(m3.groupHeader("Google Play Services"))
            addView(rootSwitchRow(
                context, m3,
                title = "GMS Optimizer",
                supporting = GMS_SUPPORTING,
                supportingView = gmsSupporting,
                // The script is a few hundred commands. Long enough to say so, since until it is
                // done the switch cannot be moved again.
                busy = { on -> if (on) "Applying. This can take a minute…" else "Undoing. This can take a minute…" },
                glyph = Icons.GMS,
                read = { PerfTweaksPrefs.getBoolean(context, PerfTweaksPrefs.KEY_GMS_OPTIMIZER) },
                write = { on ->
                    // Remembered by PerfTweaks, and only if the root shell took it: the switch
                    // says what the phone is doing, not what was asked of it.
                    PerfTweaks.setGmsOptimizer(context, on)
                },
                refusedMessage = "Couldn't change the GMS Optimizer. Check root access.",
                onSettled = { (gmsNote.getChildAt(1) as? TextView)?.text = gmsStatus(context) }
            ))
            addView(warning(context, m3,
                "While it's on, notifications, account sync and Find My Device may stop working. " +
                    "Turning it off undoes most of the changes."))
            addView(gmsNote)
        }

        val panel = M3Dialog.panel(activity).apply {
            addView(M3Dialog.scroll(activity, content), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
        }
        m3.connectRows(content)
        m3.tintWidgets(content)
        M3Dialog.show(activity, panel)
    }

    /** "5 minutes ago", and "just now" where that would say 0 minutes. */
    private fun ago(at: Long): String {
        val now = System.currentTimeMillis()
        if (now - at < DateUtils.MINUTE_IN_MILLIS) return "just now"
        return DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
    }

    /** What the switch does when it is moved. */
    @Suppress("UNUSED_PARAMETER")
    private fun gmsStatus(context: Context): String =
        "Applied when you switch it on. Switch it off and on again to apply it again."

    // ---- Cache Cleaner ------------------------------------------------------------------------

    /**
     * A clean that is running or has finished. Kept here and not in the card, so that leaving the
     * page while it runs and coming back finds it where it has got to, and a second one cannot be
     * started over the first. Touched on the main thread only.
     */
    private class CleanRun {
        /** The stage it is on, counted from 0. -1 until the root shell has started. */
        var step = -1
        var total = 1
        var label = ""

        /** Null while it runs. */
        var ok: Boolean? = null
        var freed = 0L

        /** The card showing it, if one is. */
        var onChange: (() -> Unit)? = null
    }

    private var cleanRun: CleanRun? = null
    private val main = Handler(Looper.getMainLooper())

    /** How far into a stage's share of the bar the fill drifts while that stage is running. */
    private const val CREEP = 0.9f

    /** How long that drift takes. Long: most of it is used up only by a stage that is slow. */
    private const val CREEP_MS = 7000L

    /** How long the full bar stays after a clean, before the card goes back to how it rests. */
    private const val DONE_LINGER_MS = 1600L

    private fun freeBytes(): Long = runCatching {
        android.os.StatFs(android.os.Environment.getDataDirectory().path).availableBytes
    }.getOrDefault(0L)

    private fun startClean(context: Context): CleanRun {
        val app = context.applicationContext
        val run = CleanRun()
        cleanRun = run
        Thread {
            val before = freeBytes()
            val ok = runCatching {
                // One root script, so one stage.
                main.post {
                    run.step = 0
                    run.total = 1
                    run.label = "Clearing app caches"
                    run.onChange?.invoke()
                }
                PerfTweaks.cleanCache()
            }.getOrDefault(false)
            val freed = (freeBytes() - before).coerceAtLeast(0L)
            // Here and not in the card, which may be gone by now.
            if (ok) {
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong(KEY_LAST_CLEAN, System.currentTimeMillis()).apply()
            }
            main.post {
                run.ok = ok
                run.freed = freed
                // Heard wherever in the app the user has got to: a clean can take long enough
                // to have looked away from.
                UiSounds.play(app, if (ok) UiSounds.Sound.SUCCESS else UiSounds.Sound.ERROR)
                run.onChange?.invoke()
                // It has nothing more to say, and what it would say it to is a page.
                run.onChange = null
            }
        }.start()
        return run
    }

    /**
     * Cache Cleaner as one card: what it does, when it last ran, and a full-width button. While a
     * clean runs the card is its progress: the stage it is on by name and by number, a bar and a
     * percentage.
     */
    private fun cleanerCard(context: Context, m3: M3): View {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val hero = FeatureHero(context, Icons.BROOM, CardShape.SUNNY)
        val bar = UsageBar(context).apply {
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        lateinit var button: android.widget.Button

        /** What the card says under its name once a clean it watched has finished. */
        var note: String? = null
        var percent = 0

        fun render() {
            val run = cleanRun
            val running = run != null && run.ok == null
            if (run != null && running) {
                val waiting = run.step < 0
                hero.set(
                    "Cache Cleaner",
                    if (waiting) "Waiting for root access…" else run.label + "…",
                    listOf(if (waiting) "Starting" else "Step ${run.step + 1} of ${run.total}", "$percent%")
                )
            } else {
                val last = prefs.getLong(KEY_LAST_CLEAN, 0L)
                hero.set(
                    "Cache Cleaner",
                    note ?: "Trims storage and clears every app's cache.",
                    listOf(if (last == 0L) "Never run" else "Last run ${ago(last)}")
                )
            }
            button.isEnabled = !running
            button.text = if (running) "Cleaning…" else "Clean now"
        }

        /** Shows or hides the bar, with the card growing or closing up around it. */
        fun showBar(show: Boolean) {
            if ((bar.visibility == View.VISIBLE) == show) return
            val parent = hero.parent as? ViewGroup
            if (parent != null && hero.isLaidOut && MotionPrefs.effective(context) != MotionPrefs.Preset.OFF) {
                android.transition.TransitionManager.beginDelayedTransition(
                    parent,
                    // Together: one after the other, which is the stock order, is three times
                    // as long and reads as the card hesitating.
                    android.transition.TransitionSet().apply {
                        ordering = android.transition.TransitionSet.ORDERING_TOGETHER
                        addTransition(android.transition.ChangeBounds())
                        addTransition(android.transition.Fade())
                        duration = 220L
                    }
                )
            }
            bar.visibility = if (show) View.VISIBLE else View.GONE
        }

        fun onRunChanged() {
            val run = cleanRun ?: return
            when (run.ok) {
                null -> {
                    showBar(true)
                    if (run.step >= 0) {
                        // To the start of this stage quickly and then on into it slowly, so that
                        // the bar is still moving during the stages that take a while. It stops
                        // short of the next stage's mark until that stage is really reached.
                        bar.glideTo(
                            (run.step + CREEP) / run.total,
                            CREEP_MS,
                            android.view.animation.DecelerateInterpolator(2.5f)
                        )
                    }
                }
                true -> {
                    note = if (run.freed > 0L) {
                        "Caches cleared, ${Formatter.formatShortFileSize(context, run.freed)} freed."
                    } else {
                        "Caches cleared."
                    }
                    showBar(true)
                    bar.glideTo(1f)
                    // The full bar is the last thing the progress says. Left up for a moment, and
                    // then the card is as it rests, with the result written in it.
                    bar.postDelayed({ if (cleanRun === run) showBar(false) }, DONE_LINGER_MS)
                    UiHaptics.perform(hero, UiHaptics.Kind.CONFIRM)
                }
                false -> {
                    note = if (run.step < 0) {
                        "Couldn't clean the cache. Check root access."
                    } else {
                        "The clean stopped part way through. Check root access and try again."
                    }
                    showBar(false)
                    UiHaptics.perform(hero, UiHaptics.Kind.REJECT)
                }
            }
            render()
        }

        bar.onShown = { fraction ->
            // The figure beside the bar follows what the bar is drawing, not the stage count.
            val now = (fraction * 100f).toInt()
            if (now != percent) {
                percent = now
                if (cleanRun?.ok == null && cleanRun != null) render()
            }
        }

        // One for as long as the card lives, so that the card can tell whether it is the one a
        // run is reporting to, and stop being it when its page goes.
        val watch: () -> Unit = { onRunChanged() }

        button = M3Dialog.filledButton(context, "Clean now") {
            if (cleanRun?.let { it.ok == null } == true) return@filledButton
            note = null
            percent = 0
            bar.glideTo(0f, 0L)
            startClean(context).onChange = watch
            onRunChanged()
        }
        hero.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, m3.dp(8))
            .apply { topMargin = m3.dp(14) })
        hero.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, m3.dp(52))
            .apply { topMargin = m3.dp(M3.Space.md) })

        // A clean already running, started from this page before it was left: pick it up.
        hero.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val run = cleanRun ?: return
                if (run.ok == null) {
                    run.onChange = watch
                    onRunChanged()
                }
            }
            override fun onViewDetachedFromWindow(v: View) {
                val run = cleanRun ?: return
                if (run.onChange === watch) run.onChange = null
            }
        })
        render()
        return hero
    }

    /** The GMS Optimizer's caveat, in the error container so it is read before the switch is. */
    private fun warning(context: Context, m3: M3, text: String): View = LinearLayout(context).apply {
        gravity = android.view.Gravity.TOP
        background = m3.cardShape(m3.errorContainer, M3.Metrics.groupCorner)
        setPadding(m3.dp(16), m3.dp(14), m3.dp(16), m3.dp(14))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = m3.dp(M3.Space.sm) }
        addView(TextView(context).apply {
            this.text = Icons.WARNING
            m3.styleGlyph(this, 16f, m3.onErrorContainer)
        }, LinearLayout.LayoutParams(m3.dp(24), m3.dp(24)).apply { marginEnd = m3.dp(12) })
        addView(TextView(context).apply {
            this.text = text
            m3.styleText(this, M3.Type.bodyMedium, m3.onErrorContainer)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    /**
     * A row with a switch bound to root shell reads and writes, off the main thread. [write] says
     * whether the change was made: if not, the switch goes back and [refusedMessage] is shown.
     * While it runs the row's second line is [busy]'s, and [onSettled] is called once it is done
     * either way.
     */
    private fun rootSwitchRow(
        context: Context,
        m3: M3,
        title: String,
        supporting: String,
        supportingView: TextView,
        busy: (Boolean) -> String,
        glyph: String,
        read: () -> Boolean,
        write: (Boolean) -> Boolean,
        refusedMessage: String,
        onSettled: () -> Unit
    ): LinearLayout {
        val switch = MaterialSwitch(context)
        val row = m3.row(
            title = title,
            supporting = supporting,
            supportingView = supportingView,
            glyph = glyph,
            trailing = switch
        )

        lateinit var bind: (Boolean) -> Unit
        bind = { checked ->
            switch.setOnCheckedChangeListener(null)
            switch.isChecked = checked
            switch.setOnCheckedChangeListener { _, wanted ->
                switch.isEnabled = false
                supportingView.text = busy(wanted)
                Thread {
                    val ok = runCatching { write(wanted) }.getOrDefault(false)
                    main.post {
                        switch.isEnabled = true
                        supportingView.text = supporting
                        if (!ok) {
                            bind(!wanted)
                            UiToast.error(context, refusedMessage)
                        }
                        onSettled()
                    }
                }.start()
            }
        }
        bind(read())
        return row
    }
}
