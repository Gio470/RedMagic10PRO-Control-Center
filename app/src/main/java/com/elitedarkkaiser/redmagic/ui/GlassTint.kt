package com.elitedarkkaiser.redmagic.ui

import com.google.android.material.color.utilities.Hct

/** The colour a pane of glass is washed with, and how opaque that wash is at a given Tint. */
object GlassTint {

    /** The floating bar, the docked bar and the settings button: from near-clear to near-solid. */
    const val BAR_MIN_ALPHA = 0.04f
    const val BAR_MAX_ALPHA = 0.78f

    /** Tone the wash sits at, relative to the surface it is drawn over. */
    private const val DARK_LIFT = 16.0
    private const val DARK_CEILING = 34.0
    private const val LIGHT_DROP = 11.0
    private const val LIGHT_FLOOR = 78.0

    /**
     * The same for a wash in the theme's colour. Further from the surface than the neutral wash
     * is, because a colour only reads as one with some light in it: at the neutral wash's tone a
     * dark theme's blue is navy, and through glass at an ordinary Tint that is black.
     *
     * The numbers were checked against the labels a bar carries, with Material's own colour
     * maths: eight seed colours through five palette styles, the wash at the top of the Tint
     * slider over the plain surface. The lowest contrast any of them left was 7.1:1 for primary
     * text in a dark theme and 11.4:1 in a light one, 5.4:1 and 6.2:1 for the unselected tab, and
     * 4.5:1 and 3.7:1 for the selected tab's accent. The neutral wash leaves that accent 4.2:1 in
     * a light theme, so the last figure is the palette's doing more than this wash's.
     */
    private const val THEMED_DARK_LIFT = 30.0
    private const val THEMED_DARK_CEILING = 40.0
    private const val THEMED_LIGHT_DROP = 16.0
    private const val THEMED_LIGHT_FLOOR = 78.0

    /**
     * How saturated that wash is, against the accent it is taken from. More than the accent, as
     * most of it is lost to being see-through, but in proportion to it and not up to a floor: a
     * theme chosen to be muted gets muted glass, and a monochrome one gets grey glass.
     */
    private const val THEMED_CHROMA_GAIN = 1.4
    private const val THEMED_CHROMA_MAX = 64.0

    /**
     * Bends the slider's travel towards the clear end. The top of the range has to reach a solid
     * frosted panel for the Frosted preset to mean anything, but the defaults live in the lower
     * third, and a straight line from clear to solid puts them halfway to opaque.
     */
    private const val CURVE = 1.35

    // Hct round-trips are not free and onDrawSurface runs every frame, so remember the last
    // answer. Two entries cover it: the palette only changes on a theme change, and both modes
    // never ask in the same frame.
    private var cachedKey = 0L
    private var cachedWash = 0
    private var themedKey = 0L
    private var themedLight = false
    private var themedWash = 0

    /**
     * The opaque colour to wash a pane of [surface] with. Alpha in the result is 0xFF -- how much
     * of it lands is [alphaFor]'s business.
     */
    @Synchronized
    fun wash(surface: Int, isLight: Boolean): Int {
        val key = (surface.toLong() shl 1) or (if (isLight) 1L else 0L)
        if (key == cachedKey && cachedWash != 0) return cachedWash
        val hct = Hct.fromInt(surface)
        val tone = if (isLight) {
            (hct.tone - LIGHT_DROP).coerceAtLeast(LIGHT_FLOOR)
        } else {
            (hct.tone + DARK_LIFT).coerceAtMost(DARK_CEILING)
        }
        val result = Hct.from(hct.hue, hct.chroma, tone).toInt()
        cachedKey = key
        cachedWash = result
        return result
    }

    /**
     * The opaque colour to wash a pane with when the glass takes the theme's colour: [accent]'s
     * hue, at a tone that sits over [surface] the way glass does. As with [wash], how much of it
     * lands is [alphaFor]'s business.
     */
    @Synchronized
    fun themedWash(surface: Int, accent: Int, isLight: Boolean): Int {
        val key = (surface.toLong() shl 32) or (accent.toLong() and 0xFFFFFFFFL)
        if (key == themedKey && isLight == themedLight && themedWash != 0) return themedWash
        val from = Hct.fromInt(accent)
        val under = Hct.fromInt(surface)
        val tone = if (isLight) {
            (under.tone - THEMED_LIGHT_DROP).coerceAtLeast(THEMED_LIGHT_FLOOR)
        } else {
            (under.tone + THEMED_DARK_LIFT).coerceAtMost(THEMED_DARK_CEILING)
        }
        val chroma = (from.chroma * THEMED_CHROMA_GAIN).coerceAtMost(THEMED_CHROMA_MAX)
        // Hct brings the chroma down to what the display can show at that tone, hue kept.
        val result = Hct.from(from.hue, chroma, tone).toInt()
        themedKey = key
        themedLight = isLight
        themedWash = result
        return result
    }

    /**
     * Maps the stored Tint (0..[GlassPrefs.MAX_TINT]) onto the opacity range a given kind of pane
     * can use, along [CURVE].
     */
    fun alphaFor(tint: Float, minAlpha: Float, maxAlpha: Float): Float {
        val fraction = (tint / GlassPrefs.MAX_TINT).coerceIn(0f, 1f)
        return minAlpha + Math.pow(fraction.toDouble(), CURVE).toFloat() * (maxAlpha - minAlpha)
    }

    /**
     * The wash and [alphaFor] together, as one ARGB colour ready to draw. The wash is [wash], or
     * [themedWash] when there is an [accent] to take it from.
     */
    fun colorFor(
        surface: Int,
        isLight: Boolean,
        tint: Float,
        minAlpha: Float,
        maxAlpha: Float,
        accent: Int? = null
    ): Int {
        val alpha = (alphaFor(tint, minAlpha, maxAlpha) * 255f).toInt().coerceIn(0, 255)
        val colour = if (accent != null) themedWash(surface, accent, isLight) else wash(surface, isLight)
        return (alpha shl 24) or (colour and 0x00FFFFFF)
    }

    /**
     * The wash for a bottom bar or the settings button. In the theme's colour when given the
     * [accent] to take it from, which is what Dynamic tint does.
     */
    fun bar(surface: Int, isLight: Boolean, tint: Float, accent: Int? = null): Int =
        colorFor(surface, isLight, tint, BAR_MIN_ALPHA, BAR_MAX_ALPHA, accent)
}
