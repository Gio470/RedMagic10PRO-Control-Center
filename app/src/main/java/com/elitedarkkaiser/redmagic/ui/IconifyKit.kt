package com.elitedarkkaiser.redmagic.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Small shared pieces: the info block, the empty state, slider rows and the System theme's tiles. */
object IconifyKit {
    private const val LARGE = 24f
    private const val SMALL = 4f

    /**
     * Iconify's info block: a 24dp info icon, 12dp of air, then the text -- the first line in the
     * content colour, anything after it at 75%. Returns the block and the text view, so a line
     * that changes (a count, a status) can be rewritten in place.
     */
    fun infoBlock(context: Context, text: CharSequence = ""): Pair<LinearLayout, TextView> {
        val m3 = M3(context)
        val body = TextView(context).apply {
            this.text = text
            m3.styleText(this, M3.Type.bodyMedium, m3.secondaryText(m3.onSurface))
        }
        val block = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(m3.dp(8), m3.dp(16), m3.dp(8), m3.dp(16))
            addView(m3.iconChip(Icons.INFO), LinearLayout.LayoutParams(m3.dp(M3.Metrics.iconBox), m3.dp(M3.Metrics.iconBox)))
            addView(body, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = m3.dp(12) })
        }
        return block to body
    }

    /** A large faded icon over one line of secondary text. */
    fun emptyState(context: Context, text: String, glyph: String = Icons.SEARCH): LinearLayout {
        val m3 = M3(context)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(m3.dp(32), m3.dp(32), m3.dp(32), m3.dp(24))
            addView(TextView(context).apply {
                this.text = glyph
                gravity = Gravity.CENTER
                m3.styleGlyph(this, 40f, androidx.core.graphics.ColorUtils.setAlphaComponent(
                    m3.onSurface, (255 * M3.Metrics.disabledAlpha).toInt()
                ))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(m3.dp(48), m3.dp(48)))
            addView(TextView(context).apply {
                this.text = text
                gravity = Gravity.CENTER
                m3.styleText(this, M3.Type.bodyLarge, m3.secondaryText(m3.onSurface))
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = m3.dp(16) })
        }
    }

    /**
     * A row with a slider: the icon, the title and summary with [value] opposite, and [slider]
     * under them. Joins the rows around it, see [M3.asRow].
     */
    fun sliderRow(
        context: Context,
        title: String,
        summary: String?,
        value: TextView,
        slider: View,
        glyph: String? = null
    ): LinearLayout {
        val m3 = M3(context)
        m3.styleText(value, M3.Type.labelLarge, m3.primary)
        return m3.asRow(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = m3.cardShape(m3.rowSurface, M3.Metrics.groupCorner)
            setPadding(m3.dp(M3.Metrics.listInset), m3.dp(12), m3.dp(M3.Metrics.listInset), m3.dp(4))
            minimumHeight = m3.dp(M3.Metrics.listTwoLine)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = m3.dp(M3.Space.xs) }

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (glyph != null) {
                    addView(m3.iconChip(glyph), LinearLayout.LayoutParams(
                        m3.dp(M3.Metrics.iconBox), m3.dp(M3.Metrics.iconBox)
                    ).apply { marginEnd = m3.dp(M3.Metrics.listInset) })
                }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply {
                        text = title
                        m3.styleText(this, M3.Type.bodyLarge, m3.onSurface)
                    })
                    if (summary != null) addView(TextView(context).apply {
                        text = summary
                        m3.styleText(this, M3.Type.bodyMedium, m3.secondaryText(m3.onSurface))
                        setPadding(0, m3.dp(2), 0, 0)
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(value, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = m3.dp(M3.Metrics.listInset) })
            })
            addView(slider, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, m3.dp(48)
            ).apply { topMargin = m3.dp(4) })
        })
    }

    /**
     * A tile with [preview] in a box over a one-line label. When [chosen] the box takes
     * primaryContainer inside a primary border and the label turns primary.
     */
    fun previewCard(
        context: Context,
        preview: View,
        label: String,
        chosen: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        val m3 = M3(context)
        val l = m3.dpF(LARGE)
        val s = m3.dpF(SMALL)
        val boxFill = if (chosen) m3.primaryContainer else m3.rowSurface
        val box = FrameLayout(context).apply {
            background = m3.cardFill(boxFill).apply {
                cornerRadii = floatArrayOf(l, l, l, l, s, s, s, s)
                setColor(boxFill)
                setStroke(m3.dp(2), if (chosen) m3.primary else Color.TRANSPARENT)
            }
            setPadding(m3.dp(12), m3.dp(12), m3.dp(12), m3.dp(12))
            (preview.parent as? ViewGroup)?.removeView(preview)
            addView(preview, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            ))
        }
        val strip = TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            m3.styleText(this, M3.Type.labelLarge, if (chosen) m3.onPrimary else m3.onSurface)
            maxLines = 1
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
            background = m3.cardFill(if (chosen) m3.primary else m3.rowSurface).apply {
                cornerRadii = floatArrayOf(s, s, s, s, l, l, l, l)
                setColor(if (chosen) m3.primary else m3.rowSurface)
            }
            setPadding(m3.dp(8), m3.dp(4), m3.dp(8), m3.dp(4))
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(box, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(strip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = m3.dp(2) })
            isClickable = true
            foreground = RippleDrawable(
                ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(m3.onSurface, 26)),
                null,
                GradientDrawable().apply { cornerRadius = l; setColor(Color.WHITE) }
            )
            contentDescription = if (chosen) "$label, selected" else label
            setOnClickListener { v ->
                UiSounds.play(context, UiSounds.Sound.CLICK)
                UiHaptics.perform(v, UiHaptics.Kind.TAP)
                onClick()
            }
            m3.springPress(this, pressedScale = 0.97f)
        }
    }

    /** Lays [cards] out [columns] to a row, 8dp apart, each the same width. */
    fun grid(context: Context, cards: List<View>, columns: Int): LinearLayout {
        val m3 = M3(context)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            cards.chunked(columns).forEachIndexed { rowIndex, rowCards ->
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    rowCards.forEachIndexed { i, card ->
                        addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            .apply { if (i > 0) marginStart = m3.dp(8) })
                    }
                    repeat(columns - rowCards.size) {
                        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)
                            .apply { marginStart = m3.dp(8) })
                    }
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (rowIndex > 0) topMargin = m3.dp(8) })
            }
        }
    }
}
