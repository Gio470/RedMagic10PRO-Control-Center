package com.elitedarkkaiser.redmagic.ui.phone3d

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import com.elitedarkkaiser.redmagic.state.LedState
import com.elitedarkkaiser.redmagic.ui.M3

/** The 3D phone, ready to go on a screen. Each of these is null on a phone that cannot draw it. */
internal object PhoneHero {
    /** The phone in a window of its own, for a card that has something to say beside it. */
    class Stage(val view: View, val phone: PhoneView)

    /**
     * A tap steps through [shots], resting in the first; [follow] has the phone turn by itself to
     * whatever is switched.
     */
    fun stage(context: Context, shots: List<PhoneScene.Shot>, follow: Boolean = false): Stage? {
        if (!supported(context)) return null
        PhoneLive.seed(context)
        val m3 = M3(context)
        val phone = PhoneView(context, shots).apply { scene.follow = follow }
        val window = FrameLayout(context).apply {
            background = m3.surfaceShape(wellFill(m3), STAGE_CORNER_DP)
            // A close view runs off the window's edges, and has to be cut to its corners.
            clipToOutline = true
            addView(phone, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        phone.whenFailed = { window.visibility = View.GONE }
        return Stage(window, phone)
    }

    /** A feature's own page's: the phone looking at that part of it, lit the way the page is setting it. */
    class Preview(val view: View, private val phone: PhoneView) {
        fun fanLed(state: LedState, cycleColors: List<Int>, cycleMs: Int) {
            phone.scene.cycleColors = cycleColors
            phone.scene.cycleMs = cycleMs
            phone.scene.fanLedOverride = state
            phone.refresh()
        }

        fun logoLed(state: LedState) {
            phone.scene.logoLedOverride = state
            phone.refresh()
        }

        fun shoulderLed(state: LedState) {
            phone.scene.shoulderLedOverride = state
            phone.refresh()
        }
    }

    fun preview(context: Context, vararg shots: PhoneScene.Shot): Preview? {
        if (!supported(context)) return null
        PhoneLive.seed(context)
        // Taps go round what the light shows on, then step back to see the whole phone.
        val phone = PhoneView(context, shots.toList() + PhoneScene.Shot.OVERVIEW)
        return Preview(card(context, phone, 184), phone)
    }

    /**
     * A lighting profile's page's: the whole phone lit as the profile has it, whether or not the
     * profile is in use, beside what each of its lights is set to.
     */
    class Profile(val view: View, private val phone: PhoneView, private val legend: PhoneLegend) {
        /** [changed] is the part to turn to, when this follows a choice just made. */
        fun show(fan: LedState, logo: LedState, triggers: LedState, changed: PhoneScene.Shot? = null) {
            phone.scene.fanLedOverride = fan
            phone.scene.logoLedOverride = logo
            phone.scene.shoulderLedOverride = triggers
            if (changed != null) phone.scene.look(changed)
            legend.show(fan, logo, triggers)
            phone.refresh()
        }
    }

    fun profile(context: Context): Profile? {
        val stage = stage(context, listOf(
            PhoneScene.Shot.OVERVIEW, PhoneScene.Shot.FAN, PhoneScene.Shot.LOGO, PhoneScene.Shot.TRIGGERS,
        )) ?: return null
        val m3 = M3(context)
        // A line that is tapped turns the phone to its light.
        val legend = PhoneLegend(context, stage.phone.scene, stacked = true) { shot ->
            stage.phone.scene.look(shot)
            stage.phone.refresh()
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = m3.cardShape(m3.tintedSurface, M3.Shape.extraLarge)
            setPadding(m3.dp(M3.Space.sm), m3.dp(M3.Space.sm), m3.dp(M3.Space.sm), m3.dp(M3.Space.sm))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = m3.dp(M3.Space.sm)
                bottomMargin = m3.dp(M3.Space.sm)
            }
            addView(stage.view, LinearLayout.LayoutParams(m3.dp(104), m3.dp(172)))
            addView(legend, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = m3.dp(6) })
        }
        return Profile(card, stage.phone, legend)
    }

    /** [heightDp] tall, or less on a screen too short for that, as one turned on its side is. */
    private fun card(context: Context, phone: PhoneView, heightDp: Int): FrameLayout {
        val m3 = M3(context)
        return object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val most = (resources.displayMetrics.heightPixels * 0.55f).toInt()
                super.onMeasure(
                    widthMeasureSpec, MeasureSpec.makeMeasureSpec(minOf(m3.dp(heightDp), most), MeasureSpec.EXACTLY),
                )
            }
        }.apply {
            background = m3.cardShape(m3.tintedSurface, M3.Shape.extraLarge)
            // A close view runs off the card's edges, and has to be cut to its corners.
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, m3.dp(heightDp)).apply {
                topMargin = m3.dp(M3.Space.sm)
                bottomMargin = m3.dp(M3.Space.sm)
            }
            addView(phone, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            phone.whenFailed = { visibility = View.GONE }
        }
    }

    /** A shade darker than the card it is let into, whichever way the theme runs. */
    private fun wellFill(m3: M3): Int {
        val dark = ColorUtils.calculateLuminance(m3.surface) < 0.5
        return ColorUtils.setAlphaComponent(Color.BLACK, if (dark) 64 else 20)
    }

    /** What keeps a window 12dp inside a card running with the card's own 28dp corners. */
    private const val STAGE_CORNER_DP = 16

    /** OpenGL ES 3 is what the renderer is written for. */
    private fun supported(context: Context): Boolean {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return (manager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000
    }
}
