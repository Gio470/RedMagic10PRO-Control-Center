package com.elitedarkkaiser.redmagic.ui

import android.app.Activity
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.elitedarkkaiser.redmagic.LedBrightness
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** The brightness slider on each light's own page. */
internal object LedBrightnessUi {
    /** One thread, so that levels reach the light in the order they were picked. */
    private val writes = Executors.newSingleThreadExecutor()

    /** In fives, so that a level can be gone back to. */
    private fun rounded(raw: Float): Int = (raw / 5f).roundToInt() * 5

    fun block(activity: Activity, zone: LedBrightness.Zone): LinearLayout {
        val m3 = M3(activity)
        val chip = TextView(activity).apply {
            m3.styleText(this, M3.Type.labelLarge, m3.onSecondaryContainer)
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = m3.surfaceShape(m3.secondaryContainer, M3.Shape.full)
            minWidth = m3.dp(52)
            setPadding(m3.dp(12), m3.dp(4), m3.dp(12), m3.dp(4))
        }
        fun show(raw: Float) { chip.text = "${rounded(raw)}%" }
        val start = LedBrightness.level(zone).toFloat()
        show(start)

        val slider = ComposeSlider(
            context = activity,
            initialValue = start,
            initialValueRange = LedBrightness.MIN.toFloat()..LedBrightness.FULL.toFloat(),
            onValueChange = { show(it) },
            // On release only: each level is a whole light program sent through a root shell.
            onValueChangeFinished = { raw ->
                LedBrightness.set(activity, zone, rounded(raw))
                val context = activity.applicationContext
                writes.execute {
                    if (!LedBrightness.reapply(context, zone)) UiToast.error(context, "Couldn't dim this light")
                }
            },
            onValueRendered = { show(it) }
        )

        return m3.insetGroup().apply {
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(activity).apply {
                    text = "Brightness"
                    m3.styleText(this, M3.Type.titleSmall, m3.onSurfaceVariant)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(chip)
            })
            addView(slider.view, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }
}
