package com.elitedarkkaiser.redmagic.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneHero
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneLegend
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneLive
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneScene

/**
 * Home's lead card. On one side the phone itself, in a window: its fan turning as the real one
 * does, its lights lit as they are, and turning to whatever was just switched. On the other, what
 * goes with it: how hot it is, how fast the fan is going, and what each light is set to.
 *
 * It is one view for as long as the tab lasts. The grid asks for it again each time it is laid
 * out, through [place].
 */
@SuppressLint("ViewConstructor")
internal class HomeHero(
    context: Context,
    tempGauge: ArcGauge,
    fanGauge: ArcGauge,
    /** The side with the readings is one button, for the tab all of it is set from. */
    onOpen: () -> Unit,
) : FrameLayout(context) {
    private val m3 = M3(context)
    private val fill = BackdropFill().apply { setColor(m3.tintedSurface) }

    // Every view a tap steps through; left alone, it turns to whatever is switched.
    private val stage = PhoneHero.stage(context, PhoneScene.Shot.entries, follow = true)
    private val legend = stage?.let { PhoneLegend(context, it.phone.scene, stacked = false) }

    private val lightsArrow = arrow()
    private val cooling = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(heading("Cooling", arrow()))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            // Beside the phone there is room for two small dials; without it, for two full ones.
            val dial = m3.dp(if (stage != null) SMALL_DIAL_DP else FULL_DIAL_DP)
            addView(tempGauge, LinearLayout.LayoutParams(0, dial, 1f))
            addView(fanGauge, LinearLayout.LayoutParams(0, dial, 1f).apply { marginStart = m3.dp(6) })
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = m3.dp(6) })
    }
    private val lights = legend?.let { lines ->
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(heading("Lights", lightsArrow))
            addView(lines, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = m3.dp(4) })
        }
    }
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(m3.dp(4), m3.dp(4), m3.dp(4), m3.dp(4))
        lights?.let { addView(it) }
    }

    private val showLights = Runnable {
        legend?.show(PhoneLive.fanLed, PhoneLive.logoLed, PhoneLive.shoulderLed)
    }

    /** Runs on whichever thread wrote to the hardware. */
    private val lightsChanged = Runnable {
        removeCallbacks(showLights)
        post(showLights)
    }

    init {
        background = fill
        setPadding(m3.dp(INSET_DP), m3.dp(INSET_DP), m3.dp(INSET_DP), m3.dp(INSET_DP))

        val side = FrameLayout(context).apply {
            // As tall as the phone's window wants to be, and taller if large text needs it.
            if (stage != null) minimumHeight = m3.dp(STAGE_HEIGHT_DP)
            isClickable = true
            isFocusable = true
            foreground = RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(m3.onSurface, 26)), null,
                GradientDrawable().apply { cornerRadius = m3.dpF(16f); setColor(Color.WHITE) },
            )
            addView(column, LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL,
            ))
            setOnClickListener {
                UiHaptics.perform(it, UiHaptics.Kind.TAP)
                UiSounds.play(context, UiSounds.Sound.CLICK)
                onOpen()
            }
        }
        m3.springPress(side, 0.97f)

        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            if (stage != null) {
                // A third of the screen's shorter side: wide enough for the whole phone standing
                // up, and the same whichever way the screen is turned.
                val shorter = minOf(resources.configuration.screenWidthDp, resources.configuration.screenHeightDp)
                val width = (shorter * 0.32f).toInt().coerceIn(STAGE_MIN_WIDTH_DP, STAGE_MAX_WIDTH_DP)
                addView(stage.view, LinearLayout.LayoutParams(m3.dp(width), ViewGroup.LayoutParams.MATCH_PARENT))
            }
            addView(side, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { if (stage != null) marginStart = m3.dp(10) })
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // What the poll last read, so the fan is already turning when the phone is first drawn.
        PhoneLive.fanRead(LiveHardware.fanOn, LiveHardware.fanLevel, LiveHardware.rpm)
        showLights.run()
    }

    /** Whether there is anything to put in it: the phone, or failing that the readings. */
    fun shows(readings: Boolean) = readings || (stage != null && stage.view.visibility != View.GONE)

    /**
     * Itself, taken out of wherever it was, with [radii] for corners. Without [readings] of the
     * temperature and the fan, which need root on a phone that has them, the dials are left out.
     */
    fun place(radii: FloatArray, readings: Boolean): View {
        (parent as? ViewGroup)?.removeView(this)
        fill.cornerRadii = radii
        if (readings && cooling.parent == null) column.addView(cooling, 0)
        if (!readings && cooling.parent != null) column.removeView(cooling)
        lights?.let {
            it.layoutParams = (it.layoutParams as LinearLayout.LayoutParams).apply {
                topMargin = if (readings) m3.dp(14) else 0
            }
        }
        // One arrow, on whichever heading comes first.
        lightsArrow.visibility = if (readings) View.GONE else View.VISIBLE
        return this
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (legend == null) return
        PhoneLive.watch(lightsChanged)
        showLights.run()
    }

    override fun onDetachedFromWindow() {
        PhoneLive.unwatch(lightsChanged)
        removeCallbacks(showLights)
        super.onDetachedFromWindow()
    }

    /** A group's label, as the grid writes them over its groups but smaller, with [arrow] at its end. */
    private fun heading(text: String, arrow: View) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).apply {
            this.text = text.uppercase()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, 800, false)
            letterSpacing = 0.06f
            setTextColor(m3.primary)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(arrow)
    }

    private fun arrow() = TextView(context).apply {
        text = Icons.CHEVRON
        m3.styleGlyph(this, 13f, m3.onSurfaceVariant)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private companion object {
        /** How far in from the card's edge everything sits. */
        const val INSET_DP = 12

        /** The phone's window: no shorter than this, and between these in width. */
        const val STAGE_HEIGHT_DP = 216
        const val STAGE_MIN_WIDTH_DP = 104
        const val STAGE_MAX_WIDTH_DP = 150

        const val SMALL_DIAL_DP = 84
        const val FULL_DIAL_DP = 128
    }
}
