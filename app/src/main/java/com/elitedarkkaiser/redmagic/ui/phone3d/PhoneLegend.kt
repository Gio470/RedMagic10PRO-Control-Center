package com.elitedarkkaiser.redmagic.ui.phone3d

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.elitedarkkaiser.redmagic.state.LedState
import com.elitedarkkaiser.redmagic.ui.LightingTabUi
import com.elitedarkkaiser.redmagic.ui.M3

/**
 * What each of the phone's lights is doing, a line apiece, for beside the model that shows them:
 * a spot in the light's own colour, its name, and how it is set.
 */
@SuppressLint("ViewConstructor")
internal class PhoneLegend(
    context: Context,
    private val scene: PhoneScene,
    /** Each name over its setting, for a card with the height for it; beside it otherwise. */
    stacked: Boolean,
    /** Told the part of the phone a tapped line is about. Null leaves the lines untappable. */
    onPick: ((PhoneScene.Shot) -> Unit)? = null,
) : LinearLayout(context) {
    private class Line(val row: View, val name: String, val spot: Spot, val setting: TextView, val fan: Boolean)

    private val m3 = M3(context)
    private val lines: List<Line>

    init {
        orientation = VERTICAL
        fun line(name: String, fan: Boolean, shot: PhoneScene.Shot): Line {
            val spot = Spot(context)
            val title = TextView(context).apply {
                text = name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (stacked) 14f else 13f)
                typeface = Typeface.create(Typeface.SANS_SERIF, 700, false)
                setTextColor(m3.onSurface)
                maxLines = 1
            }
            val setting = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (stacked) 12.5f else 12f)
                typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
                setTextColor(m3.onSurfaceVariant)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                if (!stacked) gravity = Gravity.END
            }
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val size = m3.dp(if (stacked) 12 else 10)
                addView(spot, LayoutParams(size, size).apply { marginEnd = m3.dp(if (stacked) 12 else 8) })
                if (stacked) {
                    setPadding(m3.dp(8), m3.dp(7), m3.dp(8), m3.dp(7))
                    addView(LinearLayout(context).apply {
                        orientation = VERTICAL
                        addView(title)
                        addView(setting)
                    }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                } else {
                    minimumHeight = m3.dp(24)
                    addView(title)
                    addView(setting, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginStart = m3.dp(8) })
                }
                if (onPick != null) {
                    isClickable = true
                    isFocusable = true
                    background = RippleDrawable(
                        ColorStateList.valueOf(ColorUtils.setAlphaComponent(m3.onSurface, 26)), null,
                        GradientDrawable().apply { cornerRadius = m3.dpF(14f); setColor(Color.WHITE) },
                    )
                    setOnClickListener { onPick(shot) }
                }
            }
            addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return Line(row, name, spot, setting, fan)
        }
        lines = listOf(
            line(if (stacked) "Fan LED" else "Fan", true, PhoneScene.Shot.FAN),
            line(if (stacked) "Logo LED" else "Logo", false, PhoneScene.Shot.LOGO),
            line(if (stacked) "Trigger LED" else "Triggers", false, PhoneScene.Shot.TRIGGER),
        )
    }

    fun show(fan: LedState, logo: LedState, triggers: LedState) {
        listOf(fan, logo, triggers).forEachIndexed { i, state ->
            val line = lines[i]
            line.spot.show(if (state.enabled) scene.coloursOf(state, line.fan) else emptyList())
            val setting = LightingTabUi.summary(state, line.fan)
            // Only when it has changed: this is called on every poll of the fan as well.
            if (line.setting.text.toString() != setting) {
                line.setting.text = setting
                line.row.contentDescription = "${line.name}: $setting"
            }
        }
    }

    /** A light's colour as a spot: filled while it is lit, an empty ring while it is off. */
    private class Spot(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        private val unlit = ColorUtils.setAlphaComponent(M3(context).onSurfaceVariant, 150)
        private var colours: List<Int> = emptyList()

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun show(colours: List<Int>) {
            if (colours == this.colours) return
            this.colours = colours
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val size = minOf(width, height).toFloat()
            val x = width / 2f
            val y = height / 2f
            if (colours.isEmpty()) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size * 0.16f
                paint.color = unlit
                canvas.drawCircle(x, y, (size - paint.strokeWidth) / 2f, paint)
                return
            }
            paint.style = Paint.Style.FILL
            box.set(x - size / 2f, y - size / 2f, x + size / 2f, y + size / 2f)
            // A pattern's colours go round from the top left, as they do on the fan's ring.
            val sweep = 360f / colours.size
            colours.forEachIndexed { i, colour ->
                paint.color = colour
                canvas.drawArc(box, 180f + i * sweep, sweep, true, paint)
            }
        }
    }
}
