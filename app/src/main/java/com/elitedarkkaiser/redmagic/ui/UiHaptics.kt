package com.elitedarkkaiser.redmagic.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Light touch vibration for the interface, with one switch in Settings to turn it off.
 *
 * Separate from the Hardware tab's Haptics, which drive the trigger actuator directly at a chosen
 * strength: these go through Android's own haptic feedback, so they feel like the rest of the
 * system and follow its Touch feedback setting too.
 */
object UiHaptics {

    enum class Kind {
        /** A row, button or card tapped. */
        TAP,
        /** A slider passing a step. */
        TICK,
        /** A switch turned on. */
        TOGGLE_ON,
        /** A switch turned off. */
        TOGGLE_OFF,
        /** Moving to another tab. */
        NAV,
        /** Something done: copied, saved, applied. */
        CONFIRM,
        /** Something refused or failed. */
        REJECT
    }

    private const val PREFS = "haptics"
    private const val KEY_ENABLED = "ui_haptics_enabled"
    private const val DEFAULT_ENABLED = true

    /** A fast slider drag passes steps quicker than a motor can usefully pulse. */
    private const val TICK_GAP_MS = 30L

    @Volatile private var enabledCache: Boolean? = null
    @Volatile private var lastTickAt = 0L

    fun enabled(context: Context): Boolean =
        enabledCache ?: context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, DEFAULT_ENABLED)
            .also { enabledCache = it }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        enabledCache = enabled
    }

    /** Vibrates for [kind] through [view], unless switched off. Main thread only. */
    fun perform(view: View?, kind: Kind) {
        if (view == null || !enabled(view.context)) return
        if (kind == Kind.TICK) {
            val now = SystemClock.uptimeMillis()
            if (now - lastTickAt < TICK_GAP_MS) return
            lastTickAt = now
        }
        view.performHapticFeedback(constantFor(kind))
    }

    /**
     * For callers holding only a context: goes through its Activity's window. From a service or
     * the application context there is no window, and nothing happens.
     */
    fun perform(context: Context, kind: Kind) = perform(windowView(context), kind)

    internal fun windowView(context: Context): View? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c.window?.decorView
            c = c.baseContext
        }
        return null
    }

    private fun constantFor(kind: Kind): Int {
        val sdk = Build.VERSION.SDK_INT
        return when (kind) {
            Kind.TAP -> HapticFeedbackConstants.VIRTUAL_KEY
            Kind.TICK ->
                if (sdk >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
                else HapticFeedbackConstants.CLOCK_TICK
            Kind.TOGGLE_ON ->
                if (sdk >= 34) HapticFeedbackConstants.TOGGLE_ON
                else HapticFeedbackConstants.VIRTUAL_KEY
            Kind.TOGGLE_OFF ->
                if (sdk >= 34) HapticFeedbackConstants.TOGGLE_OFF
                else HapticFeedbackConstants.CLOCK_TICK
            Kind.NAV -> HapticFeedbackConstants.CONTEXT_CLICK
            Kind.CONFIRM ->
                if (sdk >= 30) HapticFeedbackConstants.CONFIRM
                else HapticFeedbackConstants.VIRTUAL_KEY
            Kind.REJECT ->
                if (sdk >= 30) HapticFeedbackConstants.REJECT
                else HapticFeedbackConstants.LONG_PRESS
        }
    }
}
