package com.elitedarkkaiser.redmagic.ui.glassbar

// Ported from Gio470/NPatch (branch `miuix`):
//   manager/src/main/java/top/nkbe/npatch/ui/component/FloatingGlassBottomBar.kt
//   manager/src/main/java/top/nkbe/npatch/ui/component/miuix/animation/DampedDragAnimation.kt
//   manager/src/main/java/top/nkbe/npatch/ui/component/miuix/animation/InteractiveHighlight.kt
//   manager/src/main/java/top/nkbe/npatch/ui/component/miuix/modifier/DragGestureInspector.kt
// Behavior and visuals are kept as close to the original as this app's plain-Views/Compose-interop
// setup allows: same spring-physics drag-to-select pill, same AGSL press-highlight shader, same
// real-time blur/lens/vibrancy backdrop.

import android.annotation.SuppressLint
import android.graphics.RuntimeShader
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.Font
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import com.elitedarkkaiser.redmagic.ui.CardBackdrop
import com.elitedarkkaiser.redmagic.ui.DrawerLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * One tab's identity, shaped like NPatch's own MainTab.
 *
 * One glyph rather than NPatch's filled/outlined pair: these come from Font Awesome's solid face,
 * which has no outlined twin, and the bar already separates the selected tab from the rest by
 * colour and by the pill drawn behind it.
 */
data class GlassBottomBarTab(
    /** A Font Awesome codepoint from [com.elitedarkkaiser.redmagic.ui.Icons]. */
    val glyph: String,
    val label: String
)

/**
 * Colors the bar samples instead of NPatch's `COUITheme.colorScheme.*`, so it stays driven by
 * RedMagic's own Material You dynamic palette rather than a second theming system.
 */
data class GlassBottomBarColors(
    val background: Color,
    val container: Color,
    val accent: Color,
    val onSurface: Color,
    /** The unselected tab's colour. Dimmer and greyer than [onSurface], which in a generated dark
     *  palette is a near-white only a couple of tones off the accent. */
    val onSurfaceVariant: Color = onSurface,
    val isLightTheme: Boolean,
    // Only read by the animated background (see BackgroundType) to give its shapes some variety
    // instead of every one of them reading as the same accent color.
    val secondaryAccent: Color = accent,
    val tertiaryAccent: Color = accent,
    /**
     * The theme's accent as the palette has it, which is where the glass takes its colour from
     * when Dynamic tint is on. Not [accent]: that one is pushed to be vivid whatever the theme
     * is, and glass in a colour the theme does not have is not the theme's colour.
     */
    val tintSource: Color = accent
)

/**
 * The colour a bar's glass is washed with: neutral, or the theme's own colour with Dynamic tint
 * on, and in either case as much of it as the Tint asks for.
 */
private fun GlassBottomBarColors.glassWash(effects: com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects): Color =
    Color(
        com.elitedarkkaiser.redmagic.ui.GlassTint.bar(
            background.toArgb(), isLightTheme, effects.tintAlpha,
            accent = if (effects.themedTint) tintSource.toArgb() else null
        )
    )

/**
 * The press highlight is an AGSL RuntimeShader, which needs API 33 — the same gate NPatch uses
 * (ThemeConfig.isFloatingGlassBottomBarBlurSupported). Below that the bar falls back to the
 * plain non-blurred pill instead of crashing.
 */
fun isGlassBlurSupported(): Boolean =
    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU

private val LocalFloatingBottomBarTabScale = staticCompositionLocalOf { { 1f } }

// NPatch's tab width. It decides the pill's shape as much as the layout: the pill is CircleShape
// (a 50% corner radius), so against the 56dp pill height this 76dp gives the capsule NPatch has,
// while a near-square tab would render the very same shape as a circle.
//
// NPatch hard-codes it because 3 tabs always fit, and this bar is back to 3. The measure and cap
// below stay anyway: they cost nothing here, and they are what kept it honest at four and five.
private val FloatingBottomBarItemMaxWidth = 76.dp
private val LocalFloatingBottomBarItemMinWidth = staticCompositionLocalOf { FloatingBottomBarItemMaxWidth }
private val FloatingBottomBarHorizontalPadding = 4.dp
private val FloatingBottomBarVerticalPadding = 4.dp

/** A tab's icon: the glyph, and the box it is given, which is taller and holds it at the top. */
private val TabIconSize = 19.sp
private val TabIconBox = 24.dp

/** The gap between a tab's icon and its label, and the line the label sits on. */
private val TabLabelGap = 2.dp
private val TabLabelLineHeight = 14.sp

// The fold runs in two halves. Over the first the bar becomes a row of icons: the labels and the
// pill fade, the icons settle into the middle of a bar that has come down to their height, and
// the whole row closes up as the bar shortens. Over the second the row becomes one icon: the
// others fade, the farthest from the anchor first, and the anchor moves to the middle of what is
// by then nearly a circle. The numbers below are where in the fold, 0 to 1, each part ends.

/** The tabs' labels have faded out. */
private const val LabelFadeEnd = 0.3f

/** The pill marking the selected tab has faded out. */
private const val PillFadeEnd = 0.25f

/** The tab the bar is folding down to has taken the accent for itself. */
private const val AnchorAccentEnd = 0.2f

/** The icons are level with the middle of the bar, where the labels under them used to hold them up. */
private const val IconSettleEnd = 0.35f

/** The bar is down to the height of the bubble; from here on it only gets shorter. */
private const val HeightSettleEnd = 0.5f

/** The row stops being centred on its middle tab and starts centring on the anchor instead. */
private const val RegroupStart = 0.5f

/** How small a tab that is fading out of the fold gets on its way. */
private const val FadingTabScale = 0.8f

/** From here on the bar is one button, the bubble, and its tabs are no longer pressed. */
private const val BubbleStart = 0.5f

private fun smoothstep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * A bar's fold as the things on the bar see it: its tabs, and on the floating bar the pill over
 * them.
 *
 * Folding takes the bar from a row of tabs down to one bubble holding a single icon, the tab it is
 * anchored on. The surface shrinks to that bubble by being measured smaller (see [foldedSurface]
 * and [dockedFoldedSurface]); what is on it is moved here. The row stays centred on the surface
 * and closes up in step with it, so part way through it is a short bar of icons, and from there
 * the icons that are not the anchor fade while the anchor takes the middle, where it is the one
 * thing left.
 *
 * Both bars fold this way and differ only in where they start and end. The floating bar is a
 * capsule to begin with and shortens toward its own end edge, which stays where it is. The docked
 * bar starts as wide as the screen and seated on its bottom edge, so it has to come away from
 * both first: see [docked].
 *
 * Everything is read in layout, graphics layers and draw blocks, so the fold redraws the tabs
 * without recomposing them.
 */
@Stable
private class BarFold(
    val count: Int,
    val isLtr: Boolean,
    val accent: Color,
    /** 0 out, 1 folded, and a little under 0 on the bounce that ends an unfold. */
    val progress: () -> Float,
    /** The tab the bar folds down to. A position between two tabs while the selection moves. */
    val anchor: () -> Float,
    /** How strongly the anchor is marked as the screen showing: 0 while that is Settings. */
    val marked: () -> Float,
    /**
     * The docked bar's fold and not the floating one's. Its tabs run from one edge of the screen
     * to the other with no padding around them, its bubble ends up standing in from the screen's
     * end edge where the floating bar's is flush with the bar's own, and it bounces by rising,
     * having nowhere to stretch to.
     */
    val docked: Boolean = false,
    /**
     * This bar is not the one in use: a row of tabs while a page is open over them, or a page's
     * back bar once its page has gone. It may still be seen, on its way out, and nothing on it is
     * to be pressed.
     */
    val away: Boolean = false
) {
    /** The fold without its bounce. */
    val fraction: Float get() = progress().coerceIn(0f, 1f)

    /**
     * Whether the bar has gone far enough to be the bubble and not a row of tabs. From here the
     * bubble is the bar's one control (see [FoldedBarButton]) and nothing else on it is pressed.
     *
     * A state of its own, so that what reads it is told when it flips, twice in a fold and back,
     * and not on every frame in between.
     */
    val folded: Boolean by derivedStateOf { progress() > BubbleStart }

    /** How far the bar has come down to the bubble's height: all the way by half way through. */
    val lowered: Float get() = smoothstep(0f, HeightSettleEnd, fraction)

    /** How far the icons have settled onto the line through the middle of the bubble. */
    val settled: Float get() = smoothstep(0f, IconSettleEnd, fraction)

    /** 1 for the anchor tab and 0 for the others, in between while the selection moves. */
    fun anchorness(index: Int): Float = (1f - abs(index - anchor())).coerceIn(0f, 1f)

    /**
     * How much of a tab that is not the anchor has gone. Nothing until the bar is a row of icons,
     * then the farther from the anchor the sooner, so the row empties toward the tab it keeps.
     */
    fun gone(index: Int, fraction: Float): Float {
        val distance = abs(index - anchor()).coerceAtMost(4f)
        val away = (1f - anchorness(index))
        return smoothstep(0.4f - 0.05f * distance, 0.78f - 0.08f * distance, fraction) * away
    }

    /** The space between the bar's edge and the first of its tabs, and after the last. */
    private fun Density.rowPadding(): Float =
        if (docked) 0f else FloatingBottomBarHorizontalPadding.toPx()

    /**
     * The surface's start edge as [foldedSurface] or [dockedFoldedSurface] has it now, in px from
     * the bar's own start edge. Under 0 on the floating bar's bounce, which stretches it that way.
     */
    fun Density.glassStart(barWidth: Float): Float {
        val bubble = FabDiameter.toPx()
        return if (docked) {
            lerp(0f, barWidth - BarHorizontalPadding.toPx() - bubble, fraction)
        } else {
            lerp(0f, barWidth - bubble, progress().coerceAtMost(1f))
        }
    }

    /**
     * Its end edge. The floating bar's never moves. The docked bar's starts on the edge of the
     * screen and steps in from it as the bar comes away from the bottom.
     */
    fun Density.glassEnd(barWidth: Float): Float =
        if (docked) barWidth - BarHorizontalPadding.toPx() * lowered else barWidth

    /** How far, in px, the docked bar is above where it rests: the bounce that ends its unfold. */
    fun Density.rise(): Float =
        if (docked) (-progress()).coerceAtLeast(0f) * DockedBounce.toPx() else 0f

    /**
     * How much of its room each tab still has: 1 out, shrinking as the surface shortens, since the
     * tabs go on sharing what there is inside its padding. Never over 1, bounce or not.
     */
    fun Density.squeeze(tabWidth: Float): Float {
        if (tabWidth <= 0f) return 1f
        val padding = rowPadding()
        val barWidth = padding * 2f + tabWidth * count
        val room = glassEnd(barWidth) - glassStart(barWidth) - padding * 2f
        return (room / (tabWidth * count)).coerceIn(0f, 1f)
    }

    /**
     * How far along the bar, in px, something sitting on tab position [slot] has been moved by
     * the fold. Positive is to the right.
     */
    fun Density.shift(slot: Float, tabWidth: Float): Float {
        if (progress() == 0f || tabWidth <= 0f) return 0f
        val padding = rowPadding()
        val barWidth = padding * 2f + tabWidth * count
        // Under 0, on the floating bar's bounce, the surface is wider than the bar, and the row
        // rides out with it, still centred on it.
        val glassCentre = (glassStart(barWidth) + glassEnd(barWidth)) / 2f
        val spacing = tabWidth * squeeze(tabWidth)
        // Which tab sits on the middle of the surface: the row's own middle to begin with, so that
        // at rest every tab is exactly where the row laid it out, and the anchor by the end.
        val centred = lerp((count - 1) / 2f, anchor(), smoothstep(RegroupStart, 1f, fraction))
        val folded = glassCentre + (slot - centred) * spacing
        val rest = padding + tabWidth * (slot + 0.5f)
        return if (isLtr) folded - rest else rest - folded
    }
}

private val LocalBarFold = staticCompositionLocalOf<BarFold?> { null }

/**
 * Sizes the bar's surface for the fold: from the whole slot it is given down to a circle the size
 * of the Settings button, held against the slot's end edge and centred on its height.
 *
 * A real change of size rather than a scale. Scaled, a capsule's round ends and everything drawn
 * on it squash, and glass under a scale it does not know about samples the wrong part of what is
 * behind it. Measured smaller, it is simply a shorter bar that draws itself properly. The slot
 * keeps its size throughout, so nothing around the bar is laid out again.
 */
private fun Modifier.foldedSurface(progress: () -> Float): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val slotWidth = constraints.maxWidth
    val slotHeight = constraints.maxHeight
    val bubble = FabDiameter.roundToPx().coerceAtMost(minOf(slotWidth, slotHeight))
    val at = progress()
    // Under 0 the width runs past the slot, which is the bounce. The height stays out of it, and
    // is done early: by half way the bar is as low as it will get and only shortens from there.
    val width = lerp(slotWidth.toFloat(), bubble.toFloat(), at.coerceAtMost(1f)).fastRoundToInt()
    val lowered = smoothstep(0f, HeightSettleEnd, at.coerceIn(0f, 1f))
    val height = lerp(slotHeight.toFloat(), bubble.toFloat(), lowered).fastRoundToInt()
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(slotWidth, slotHeight) {
        placeable.placeRelative(slotWidth - width, (slotHeight - height) / 2)
    }
}

/** The space above and below the docked bar's row of tabs. */
private val DockedRowPadding = 10.dp

/** The space above and below what is in a docked tab, and the height of the box its icon is in. */
private val DockedItemPadding = 4.dp
private val DockedIconBoxHeight = 32.dp

/**
 * How far above the navigation inset the docked bar's bubble stands. It is where the Settings
 * button stands beside the floating bar, so both styles fold down to the same spot.
 */
private val DockedBubbleLift = 16.dp

/**
 * How high the docked bar's top edge would go at a fold of -1. The spring that unfolds the bar
 * runs under 0 by a few hundredths, so this comes to a rise of a few dp: the bar lands and settles.
 */
private val DockedBounce = 140.dp

/**
 * Sizes the docked bar's surface for the fold: from the whole slot, which is as wide as the screen
 * and runs on down past the bottom of it, to a circle the size of the Settings button, standing
 * clear of the screen's end and bottom edges.
 *
 * Over the first half the bar comes away from the edges: its bottom lifts into view, its end edge
 * steps in, and (in the bar itself) its corners round up to the bubble's. By half way it is a
 * capsule as high as the bubble, and from there it only shortens, as the floating bar does.
 * Measured, not scaled, for the reasons [foldedSurface] gives.
 *
 * [sunk] is how much of the slot's height is under the row of tabs: the rounding that is pushed
 * off the screen, and the navigation inset.
 */
private fun Modifier.dockedFoldedSurface(
    fold: BarFold,
    sunk: Dp,
    /** How far the bar is a page's back row and not the row of tabs, which is the lower of the two. */
    backness: () -> Float = { 0f }
): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val slotWidth = constraints.maxWidth
    val slotHeight = constraints.maxHeight
    val lowered = fold.lowered
    val bubbleBottom = slotHeight - sunk.toPx() - DockedBubbleLift.toPx()
    val start = with(fold) { glassStart(slotWidth.toFloat()) }
    val end = with(fold) { glassEnd(slotWidth.toFloat()) }
    // Out, the bar is as high as the row on it, and a page's back row is the lower one: the slot
    // is the row of tabs', and the bar's top comes down in it by the difference.
    val backRowHeight = (DockedRowPadding * 2 + BackButtonSize + sunk).toPx()
    val restTop = (slotHeight - backRowHeight).coerceAtLeast(0f) * backness().coerceIn(0f, 1f)
    val top = lerp(restTop, bubbleBottom - FabDiameter.toPx(), lowered) - with(fold) { rise() }
    val bottom = lerp(slotHeight.toFloat(), bubbleBottom, lowered)
    // Sized first and then placed from its end and bottom edges, so that folded it is exactly the
    // bubble's size whatever its edges come to when they are rounded to whole pixels.
    val width = (end - start).fastRoundToInt().coerceAtLeast(0)
    val height = (bottom - top).fastRoundToInt().coerceAtLeast(0)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(slotWidth, slotHeight) {
        placeable.placeRelative(end.fastRoundToInt() - width, bottom.fastRoundToInt() - height)
    }
}

/**
 * Top-level entry point: hosts [contentView] (this app's classic-View screen content) full-bleed
 * and floats the NPatch glass bar over it.
 */
@Composable
fun GlassBarScaffold(
    contentView: View,
    isLoading: () -> Boolean,
    onSettings: () -> Unit,
    tabs: List<GlassBottomBarTab>,
    selectedIndex: () -> Int,
    onSelected: (Int) -> Unit,
    colors: GlassBottomBarColors,
    modifier: Modifier = Modifier,
    isBlurEnabled: Boolean = isGlassBlurSupported(),
    backgroundType: com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType =
        com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType.NONE,
    /** How far the tab row has folded down to one bubble, led by the shared content scroll (see
     *  MainActivity's onContentScrollDelta). Both bars fold: the floating one to a bubble beside
     *  the Settings FAB, the docked one to a bubble where that FAB would be. Null keeps the bar
     *  out for good. */
    collapse: BarCollapseState? = null,
    /** The folded bar was tapped. It unfolds by itself; this is for the tap's sound and feel. */
    onBarExpand: () -> Unit = {},
    /** True while Settings is the visible tab. Settings is then the selected destination: the
     *  FAB lights up as one, and the tab row's indicator steps aside rather than keep marking the
     *  tab you came from. */
    isOnSettings: () -> Boolean = { false },
    /**
     * Swaps the floating pill for the docked bar ported from AxManager -- full width, seated on
     * the bottom edge, Settings as a tab of its own rather than a FAB beside it. See
     * [DockedGlassBottomBar].
     */
    dockedBar: () -> Boolean = { false },
    /** Essentials-style blur under the top edge and the bottom bar. See [EdgeBlur]. */
    edgeBlur: () -> Boolean = { true },
    /** What the loading screen says it is waiting on. */
    loadingMessage: () -> String = { "Starting up…" },
    /**
     * The blur/refraction numbers both bars are drawn with, set in the Glass playground. A lambda
     * rather than a value so a change applies on the next frame -- the playground is a separate
     * Activity, and this one is behind it, still composed.
     */
    effects: () -> com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects = { com.elitedarkkaiser.redmagic.ui.GlassPrefs.DEFAULT },
    /**
     * The name of the page currently open over the tabs, or null when none is.
     *
     * Non-null puts the bar in back mode -- see [BackGlassBar]. A page opened from a row is the
     * one place a tab row has nothing to say, so the bar spends that time being the way out of it
     * instead.
     */
    backTitle: () -> String? = { null },
    onBack: () -> Unit = {}
) {
    val cardBackground = rememberGraphicsLayer()
    val hostView = LocalView.current
    DisposableEffect(cardBackground) {
        onDispose { CardBackdrop.clear(cardBackground) }
    }
    // Also recorded for the edge blur alone, when the bar itself is set to plain.
    val backdrop = if (isBlurEnabled || (edgeBlur() && isGlassBlurSupported())) {
        rememberLayerBackdrop {
            drawRect(colors.background)
            drawContent()
        }
    } else {
        null
    }

    val collapseState = collapse ?: remember { BarCollapseState() }
    // The fold's spring runs on this composition's frame clock, so it is handed the scope to run in.
    val collapseScope = rememberCoroutineScope()
    SideEffect { collapseState.scope = collapseScope }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // The background fill/animation and contentView are recorded into the backdrop TOGETHER,
        // as one Box, rather than attaching layerBackdrop to contentView alone. The blur/lens
        // effects below (bar, FAB, loading overlay) all sample that one recorded layer, and
        // contentView's own root is deliberately left transparent now (see MainUiLauncher) so an
        // animated background can show through its gaps -- recording contentView alone would then
        // capture those gaps as literal transparent holes, which blur badly (a bright seam where
        // recorded-transparent meets recorded-opaque, worst right at the screen edges).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        cardBackground.record { this@drawWithContent.drawContent() }
                        drawLayer(cardBackground)
                        CardBackdrop.update(cardBackground, hostView, this)
                    }
                    .background(colors.background)
            ) {
                if (backgroundType != com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType.NONE) {
                    val scheme = if (colors.isLightTheme) {
                        androidx.compose.material3.lightColorScheme(
                            primary = colors.accent,
                            secondary = colors.secondaryAccent,
                            tertiary = colors.tertiaryAccent,
                            background = colors.background
                        )
                    } else {
                        androidx.compose.material3.darkColorScheme(
                            primary = colors.accent,
                            secondary = colors.secondaryAccent,
                            tertiary = colors.tertiaryAccent,
                            background = colors.background
                        )
                    }
                    androidx.compose.material3.MaterialTheme(colorScheme = scheme) {
                        com.elitedarkkaiser.redmagic.ui.backgrounds.AnimatedBackground(
                            type = backgroundType,
                            resolvedType = remember(backgroundType) {
                                if (backgroundType == com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType.RANDOM) {
                                    com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType.RANDOMIZABLE.random()
                                } else {
                                    null
                                }
                            }
                        )
                    }
                }
            }

            AndroidView(
                factory = { contentView },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (edgeBlur()) {
            // The status bar is hidden in this app, so the band is sized for the cutout area
            // plus the start of the content, and grows with the status bar when it is shown.
            val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            EdgeBlur(
                backdrop = if (isGlassBlurSupported()) backdrop else null,
                tint = colors.container,
                top = true,
                height = topInset * 1.15f + 48.dp,
                modifier = Modifier.align(Alignment.TopCenter)
            )
            EdgeBlur(
                backdrop = if (isGlassBlurSupported()) backdrop else null,
                tint = colors.container,
                top = false,
                height = 130.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // NPatch's 76dp tabs, narrowed only if this screen can't seat them all at that width.
        // Three always fit, so this resolves to the full 76dp. Accounts for the same 12dp
        // horizontal padding on both edges, the bar's own inner padding, and the fixed end
        // reservation for the Settings FAB (see BarToFabGap/FabDiameter) -- all of it competes
        // for the same available width even though the bar and FAB no longer share one Row.
        val available = maxWidth - BarHorizontalPadding * 2 - FloatingBottomBarHorizontalPadding * 2 -
            BarToFabGap - FabDiameter
        val itemMinWidth = minOf(FloatingBottomBarItemMaxWidth, available / tabs.size)

        // The bar has two faces, the row of tabs and a page's back bar, and goes from one to the
        // other on a spring instead of being swapped between frames: 0 is the tabs, 1 the back bar.
        val back = backTitle()
        val pageOpen = back != null
        val swap = remember { Animatable(if (pageOpen) 1f else 0f) }
        val motionContext = LocalContext.current
        LaunchedEffect(pageOpen) {
            val to = if (pageOpen) 1f else 0f
            val still = com.elitedarkkaiser.redmagic.ui.MotionPrefs.effective(motionContext) ==
                com.elitedarkkaiser.redmagic.ui.MotionPrefs.Preset.OFF
            if (still) swap.snapTo(to) else swap.animateTo(to, SwapSpring)
        }
        // The name the back bar goes out under, when there is no longer a page to ask.
        val titleKept = remember { arrayOf("") }
        if (back != null) titleKept[0] = back
        val shownTitle = back ?: titleKept[0]
        val pageOpenNow by rememberUpdatedState(pageOpen)
        // The back bar is there from the frame a page opens until it has finished leaving, and the
        // Settings button is gone only once the back bar has finished arriving. States of their
        // own, so the change of face redraws the bar each frame and recomposes it twice.
        val backShowing by remember { derivedStateOf { pageOpenNow || swap.value > 0f } }
        val fullyBack by remember { derivedStateOf { pageOpenNow && swap.value >= 1f } }

        // The bar and the Settings FAB enter/exit together on the loading state, as one wrapping
        // Box, but position independently *within* it: HorizontalFloatingToolbarAsScaffoldFabSample
        // (per the reference screenshots) keeps its FAB fixed near the screen's end edge in both
        // its collapsed and expanded states -- Scaffold's FabPosition.End -- and only grows or
        // shrinks the toolbar to the FAB's left.
        if (dockedBar()) {
            AnimatedVisibility(
                visible = !isLoading(),
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(durationMillis = 450, delayMillis = 250)) +
                    slideInVertically(
                        animationSpec = tween(durationMillis = 450, delayMillis = 250),
                        initialOffsetY = { it }
                    ),
                exit = fadeOut(tween(durationMillis = 150)) +
                    slideOutVertically(
                        animationSpec = tween(durationMillis = 150),
                        targetOffsetY = { it }
                    )
            ) {
                // One surface for both faces, the row of tabs' own. A page's back row is laid over
                // it while there is a page, and for the moment after, and the two rows trade
                // places on it while it comes down to the height of whichever is staying.
                Box(contentAlignment = Alignment.BottomCenter) {
                    DockedGlassBottomBar(
                        tabs = tabs,
                        selectedIndex = selectedIndex,
                        onSelected = onSelected,
                        onSettings = onSettings,
                        isOnSettings = isOnSettings,
                        collapse = collapseState,
                        onExpand = onBarExpand,
                        colors = colors,
                        backdrop = backdrop,
                        isBlurEnabled = isBlurEnabled,
                        effects = effects(),
                        away = pageOpen,
                        swap = { swap.value }
                    )
                    if (backShowing) {
                        DockedBackGlassBar(
                            title = shownTitle,
                            onBack = onBack,
                            colors = colors,
                            effects = effects(),
                            collapse = collapseState,
                            live = pageOpen,
                            swap = { swap.value }
                        )
                    }
                }
            }
        } else AnimatedVisibility(
            visible = !isLoading(),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(durationMillis = 450, delayMillis = 250)) +
                slideInVertically(
                    animationSpec = tween(durationMillis = 450, delayMillis = 250),
                    initialOffsetY = { it }
                ),
            exit = fadeOut(tween(durationMillis = 150)) +
                slideOutVertically(
                    animationSpec = tween(durationMillis = 150),
                    targetOffsetY = { it }
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    // NPatch: 12.dp + the navigation bar inset (MainScreen.kt).
                    .padding(
                        bottom = 12.dp + WindowInsets.navigationBars
                            .asPaddingValues()
                            .calculateBottomPadding()
                    ),
                // Centers the bar and the FAB vertically against each other (they differ in
                // height, 64dp vs the FAB's 56dp) while aligning both to the end edge -- each
                // child's own end padding below is what then pins it a fixed distance in from
                // that edge, independent of the other child's size.
                contentAlignment = Alignment.CenterEnd
            ) {
                val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
                // Both faces share the slot. The row of tabs is always here; a page's back bar is
                // under it while there is a page, and for the moment after. What goes from one to
                // the other is a single surface, the back bar's: it starts out exactly where the
                // row of tabs' is and gives it back there (see BackGlassBar), while what is on
                // each of them fades and slides the way the page itself does.
                var tabRowWidth by remember { mutableIntStateOf(0) }

                if (backShowing) {
                    // First, and so under the row of tabs: its surface is solid, and laid over
                    // them it would hide the tabs it is taking over from before they had faded.
                    // With a page open nothing on the row of tabs takes a press (BarFold.away),
                    // so a press there comes through to this. The whole width of the screen, and
                    // it keeps its own distance from the edges: folded, it is a bubble in the
                    // corner the Settings button has left.
                    BackGlassBar(
                        title = shownTitle,
                        onBack = onBack,
                        colors = colors,
                        backdrop = backdrop,
                        isBlurEnabled = isBlurEnabled,
                        effects = effects(),
                        collapse = collapseState,
                        live = pageOpen,
                        swap = { swap.value },
                        tabRowWidth = { tabRowWidth },
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                // Folds down to a single bubble beside the Settings FAB as the content scrolls
                // down, and back out as it scrolls up: BarCollapseState is the motion and
                // FloatingGlassBottomBar the shape. The slot it is laid out in keeps its size the
                // whole way and nothing out here scales it, because glass that is scaled from
                // outside samples the wrong part of what is behind it.
                Box(
                    modifier = Modifier
                        .padding(end = BarHorizontalPadding + BarToFabGap + FabDiameter)
                        .onSizeChanged { tabRowWidth = it.width }
                        .graphicsLayer {
                            val gone = smoothstep(0f, SwapTabsGone, swap.value)
                            alpha = 1f - gone
                            translationX = -SwapSlide.toPx() * gone * if (isLtr) 1f else -1f
                        }
                ) {
                    CompositionLocalProvider(
                        LocalFloatingBottomBarItemMinWidth provides itemMinWidth
                    ) {
                        GlassBottomBar(
                            tabs = tabs,
                            selectedIndex = selectedIndex,
                            onSelected = onSelected,
                            isOnSettings = isOnSettings,
                            collapse = collapseState,
                            onExpand = onBarExpand,
                            colors = colors,
                            backdrop = backdrop,
                            isBlurEnabled = isBlurEnabled,
                            effects = effects(),
                            away = pageOpen,
                            handedOff = { backShowing }
                        )
                    }
                }
                // Not here at all once a page's bar has taken over: the corner it stands in is
                // where that bar's bubble goes, and where the page shows until it does. From
                // inside a page Settings would only land you on a tab behind it, so on the way
                // out it is seen and not pressed.
                if (!fullyBack) {
                    SettingsFab(
                        onClick = { if (!pageOpen) onSettings() },
                        selected = isOnSettings(),
                        colors = colors,
                        backdrop = backdrop,
                        isBlurEnabled = isBlurEnabled,
                        effects = effects(),
                        // The gear turns with the fold: a quarter turn, which lands its teeth where
                        // they started, so both ends look the same and only the motion between
                        // them shows.
                        spin = { collapseState.progress * 90f },
                        modifier = Modifier
                            .padding(end = BarHorizontalPadding)
                            // Fades where it stands. It is glass, and glass that is slid about
                            // from outside goes on showing what was behind it where it started.
                            .graphicsLayer { alpha = 1f - smoothstep(0f, SwapTabsGone, swap.value) }
                    )
                }
            }
        }

        // Last in the Box, so it covers the bar too: while loading the bar must be both hidden
        // and unreachable, and on the way out the bar slides back in *behind* the clearing blur
        // rather than popping in sharp on top of it.
        LoadingOverlay(
            isLoading = isLoading,
            colors = colors,
            message = loadingMessage,
            modifier = Modifier.align(Alignment.Center)
        )

        // Over all of it: the drawers CardDrawer opens, blurring this backdrop behind them.
        DrawerLayer(backdrop)
    }
}

/** NPatch applies this to the bar itself (MainScreen.kt: `Modifier.padding(horizontal = 12.dp)`). */
private val BarHorizontalPadding = 12.dp

/** Gap between the tab pill's fixed right edge and the Settings FAB's fixed left edge. Part of
 *  the bar's own constant end padding in [GlassBarScaffold] (alongside [FabDiameter] and
 *  [BarHorizontalPadding]), which is what keeps that edge pinned just left of the FAB regardless
 *  of which of the two is currently animating. */
private val BarToFabGap = 12.dp

/** [FloatingActionButtonDefaults]' own default container size, needed up front to reserve room
 *  for the FAB when the tab row is deciding how much width it can spend on each tab. Also the
 *  size the tab row folds down to, so that folded it sits beside the FAB as its twin. */
private val FabDiameter = 56.dp

/** The space between the floating back bar's ends and what is on it. */
private val BackBarPadding = 8.dp

/** The back button: the disc the arrow is on. */
private val BackButtonSize = 48.dp

/** How far in from the screen's edges the docked back bar's button and title stand. */
private val DockedBackInset = 12.dp

/** The back button's disc has faded out, leaving the arrow on the bar's own surface. */
private const val BackDiscFadeEnd = 0.5f

/**
 * The page's name has faded out. Sooner than a tab's label does ([LabelFadeEnd]): the name rides
 * the bar's start edge, which is on its way to the far corner, and has to be gone before that
 * carries it past the bar's end edge.
 */
private const val BackTitleFadeEnd = 0.2f

/**
 * The spring the bar goes between its row of tabs and a page's back bar on. Without a bounce: at
 * each end of it one surface is handed over for another drawn in the same place, and a spring
 * that ran past the end would hand it over, take it back and hand it over again.
 */
private val SwapSpring = spring<Float>(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = 0.001f)

/** How far through the change of face the row of tabs has faded out. */
private const val SwapTabsGone = 0.4f

/** Between which points of it the back bar's button and name fade in. */
private const val SwapBackStart = 0.35f
private const val SwapBackShown = 0.85f

/**
 * How far what is on the bar slides as it changes face: the tabs off toward the start as a page
 * comes in from the end, and the back bar's row in behind them, the way the page itself moves.
 */
private val SwapSlide = 14.dp

/**
 * How much wider, on each side, the floating back bar would be at a fold of -1. As with
 * [DockedBounce], the spring that unfolds the bar runs under 0 by a few hundredths, so this comes
 * to a few dp.
 */
private val BackBarBounce = 90.dp

/**
 * The bar in back mode: a way out of a page, and the page's name.
 *
 * It folds as the tab bar does when the page scrolls, down to a bubble in the corner the Settings
 * button has beside the tabs. What is left in the bubble is the back button, so the bubble is
 * still the way out: pressing it goes back, it does not bring the bar out first. The page's name
 * is what goes, and scrolling back up returns it.
 *
 * Laid out by hand because of where it starts: sized to what is on it and centred, which only its
 * own measurement can say. So one layout measures the row, sizes the surface around it or down
 * toward the bubble, and moves the row along with the surface's start edge, where the button is.
 *
 * It comes out of the row of tabs as a page opens, and goes back into it as the page closes
 * ([swap]). Its surface starts as that row's own, in the same place at the same size, and is
 * drawn in that one's stead from there to where this bar stands, so that the bar is seen to
 * change and not to be changed for another.
 */
@Composable
private fun BackGlassBar(
    title: String,
    onBack: () -> Unit,
    colors: GlassBottomBarColors,
    backdrop: Backdrop?,
    isBlurEnabled: Boolean,
    effects: com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects,
    modifier: Modifier = Modifier,
    /** How far the bar has folded. Null keeps it out for good. */
    collapse: BarCollapseState? = null,
    /** False once its page has gone and it is on its way out: seen, and not to be pressed. */
    live: Boolean = true,
    /**
     * How far the bar has come from being the row of tabs: 0 to 1 as a page opens, and back as it
     * closes.
     */
    swap: () -> Float = { 1f },
    /**
     * How wide the row of tabs is with the space before it, in px, which is what says where that
     * row's surface is for this one to start from. 0 for no row of tabs to come out of.
     */
    tabRowWidth: () -> Int = { 0 }
) {
    val frosted = backdrop != null && isBlurEnabled
    val containerColor = colors.glassWash(effects)
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val accent = colors.accent
    val fold = remember(collapse, isLtr, accent, live) {
        BarFold(
            count = 1,
            isLtr = isLtr,
            accent = accent,
            progress = { collapse?.progress ?: 0f },
            anchor = { 0f },
            marked = { 0f },
            away = !live
        )
    }
    // How far the bar is its own and no longer the row of tabs'.
    val across = { if (tabRowWidth() > 0) swap().coerceIn(0f, 1f) else 1f }

    Layout(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp),
        content = {
            // The surface: a capsule at any size, so it needs no shape of its own for the fold.
            Box(
                if (frosted) {
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            blur(effects.blurRadiusDp.dp.toPx())
                            lens(
                                // Capped at the capsule's own radius, the way the docked bar
                                // caps it: past that the refraction shader's seam reaches into
                                // the band and shows up as diagonal wedges. The row of tabs has
                                // no cap, so where this is drawn for that row's surface it has
                                // none either, and is the same glass.
                                refractionHeight = lerp(
                                    effects.refractionHeightDp,
                                    minOf(effects.refractionHeightDp, 32f),
                                    across()
                                ).dp.toPx(),
                                refractionAmount = effects.refractionAmountDp.dp.toPx(),
                                depthEffect = effects.depthEffect,
                                chromaticAberration = effects.dispersion
                            )
                        },
                        highlight = { Highlight.Default },
                        shadow = {
                            Shadow.Default.copy(
                                color = Color.Black.copy(if (colors.isLightTheme) 0.06f else 0.12f)
                            )
                        },
                        onDrawSurface = { drawRect(containerColor) }
                    )
                } else {
                    Modifier.background(containerColor.copy(alpha = 0.94f), CircleShape)
                }
            )
            Row(
                // Sized to what is on it, not to the screen -- the way essentials' own toolbar
                // is, and the reason it reads as a floating control rather than as a bar bolted
                // to the bottom edge.
                modifier = Modifier.padding(horizontal = BackBarPadding),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BackBarButton(onBack, colors, fold)
                Text(
                    text = title,
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .graphicsLayer {
                            alpha = 1f - smoothstep(0f, BackTitleFadeEnd, fold.fraction)
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }
                        .padding(horizontal = 12.dp)
                        // Bounded rather than free, at essentials' own limits: a floor so the bar
                        // is not a nub for a one-word page, and a ceiling so a long name cannot
                        // stretch it across the whole screen.
                        .widthIn(min = 100.dp, max = 250.dp)
                )
                // Balance the back button so the title is centered across the whole capsule.
                Spacer(Modifier.size(BackButtonSize))
            }
            // The whole bubble, where the button on it is a little smaller than it.
            FoldedBarButton(fold, "Back", "Go back", onClick = onBack)
        }
    ) { measurables, constraints ->
        val slotWidth = constraints.maxWidth
        val slotHeight = constraints.maxHeight
        val margin = BarHorizontalPadding.roundToPx()
        val row = measurables[1].measure(
            Constraints(
                maxWidth = (slotWidth - margin * 2).coerceAtLeast(0),
                minHeight = slotHeight,
                maxHeight = slotHeight
            )
        )
        val lowered = fold.lowered
        // In whole pixels, as foldedSurface has it.
        val bubble = FabDiameter.roundToPx().toFloat()
        // Its own place. Out, the bar is as wide as what is on it and stands in the middle of the
        // screen. Folded, it is the bubble, standing in from the screen's end edge. Its end edge
        // gets there early, with its height; its start edge takes the whole fold, and brings the
        // button with it.
        val restStart = (slotWidth - row.width) / 2f
        val ownStart = lerp(restStart, slotWidth - margin - bubble, fold.fraction)
        val ownEnd = lerp(restStart + row.width, (slotWidth - margin).toFloat(), lowered)
        // The row of tabs' place, worked out the way foldedSurface works it out: its end edge
        // against the Settings button, and its start edge closing up to that as it folds.
        val tabsWidth = (tabRowWidth() - margin).coerceAtLeast(0).toFloat()
        val tabsEnd = (slotWidth - (BarHorizontalPadding + BarToFabGap + FabDiameter).roundToPx()).toFloat()
        val tabsStart = tabsEnd - lerp(tabsWidth, bubble, fold.progress().coerceAtMost(1f))
        // And where it is between the two.
        val into = across()
        val start = lerp(tabsStart, ownStart, into)
        val end = lerp(tabsEnd, ownEnd, into)
        // The bounce that ends an unfold: a little wider on both sides, and back. Its own, so
        // there is none of it where it is drawn for the row of tabs, which has its own bounce
        // in its width already.
        val stretch = (-fold.progress()).coerceAtLeast(0f) * BackBarBounce.toPx() * into
        val width = (end - start + stretch * 2f).fastRoundToInt().coerceAtLeast(0)
        val height = lerp(slotHeight.toFloat(), bubble, lowered).fastRoundToInt()
        val surface = measurables[0].measure(Constraints.fixed(width, height))
        val button = measurables.getOrNull(2)?.measure(Constraints())
        // The button stands a little in from the bar's start edge, and closes that up until it is
        // in the middle of the bubble.
        val closeUp = (BackBarPadding.toPx() - (bubble - BackButtonSize.toPx()) / 2f) * lowered
        // Between the two places the bar is not the width its own place would make it, and what
        // is on it keeps to the middle of the bar by half of the difference.
        val centring = ((end - start) - (ownEnd - ownStart)) / 2f
        layout(slotWidth, slotHeight) {
            surface.placeRelative((end + stretch).fastRoundToInt() - width, (slotHeight - height) / 2)
            // In a layer of its own, so that moving it is moving that and not drawing it again.
            row.placeRelativeWithLayer((start - closeUp + centring).fastRoundToInt(), 0) {
                // In from the end, as the page comes in from there, once the tabs have gone the
                // other way; and back out that way ahead of them.
                val shown = smoothstep(SwapBackStart, SwapBackShown, swap())
                alpha = shown
                translationX = SwapSlide.toPx() * (1f - shown) * if (isLtr) 1f else -1f
            }
            button?.placeRelative(slotWidth - margin - button.width, (slotHeight - button.height) / 2)
        }
    }
}

/**
 * The back bar's button: the arrow, on a disc that sets it apart from the surface it is on. The
 * disc goes as the bar folds, since what the bar folds down to is this button, and by then the
 * surface is its own.
 */
@Composable
private fun BackBarButton(onBack: () -> Unit, colors: GlassBottomBarColors, fold: BarFold) {
    Box(
        modifier = Modifier
            .size(BackButtonSize)
            .clip(CircleShape)
            .drawBehind {
                drawRect(
                    colors.background,
                    alpha = 1f - smoothstep(0f, BackDiscFadeEnd, fold.fraction)
                )
            }
            .semantics {
                contentDescription = "Back"
                // Folded, the bubble over this is the button a screen reader is told about, so
                // that there is one way back to find and not two. This one goes on taking
                // presses, since until the fold is done it is not yet under the bubble.
                //
                // On its way out, its page already gone, it is neither found nor pressed: there
                // is nothing left for it to go back from.
                if (fold.folded || fold.away) hideFromAccessibility()
            }
            .then(if (fold.away) Modifier else Modifier.clickable(onClick = onBack)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = com.elitedarkkaiser.redmagic.ui.Icons.BACK,
            color = colors.accent,
            fontSize = 17.sp,
            fontFamily = faSolid(),
            lineHeight = 17.sp,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * One edge of essentials' progressive blur (sameerasw/essentials, ProgressiveBlurModifier.kt):
 * what scrolls under the top edge or the bottom bar is blurred, strongest at the screen edge and
 * fading to sharp toward the middle, with essentials' tinted gradient over it.
 */
@Composable
private fun EdgeBlur(
    backdrop: Backdrop?,
    tint: Color,
    top: Boolean,
    height: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    val fade = if (top) {
        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black, Color.Transparent))
    } else {
        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
    }
    val overlay = if (top) {
        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tint.copy(alpha = 0.65f), Color.Transparent))
    } else {
        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, tint.copy(alpha = 0.65f)))
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        if (backdrop != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    // Offscreen so the mask below cuts the blurred band, not what is under it.
                    .graphicsLayer {
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(fade, blendMode = BlendMode.DstIn)
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { androidx.compose.ui.graphics.RectangleShape },
                        effects = { blur(14.dp.toPx()) }
                    )
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(overlay)
        )
    }
}

/**
 * Back mode for the docked bar: the back button at the start and the page's name centred. A row
 * and no more: the surface under it is [DockedGlassBottomBar]'s, which is the one surface for the
 * row of tabs and for this, so that the bar stays where it is while what is on it changes. It
 * folds the same way in both, to the same bubble, and here the back button is what is left in it
 * (see [BackGlassBar]).
 */
@Composable
private fun DockedBackGlassBar(
    title: String,
    onBack: () -> Unit,
    colors: GlassBottomBarColors,
    effects: com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects,
    /** How far the bar has folded. Null keeps it out for good. */
    collapse: BarCollapseState? = null,
    /** False once its page has gone and it is on its way out: seen, and not to be pressed. */
    live: Boolean = true,
    /** How far the bar is this row and not the row of tabs: 0 to 1 as a page opens. */
    swap: () -> Float = { 1f }
) {
    val corner = effects.dockedCornerDp.dp
    // Under the row, as in DockedGlassBottomBar: the bottom rounding, which is pushed off the
    // screen by the same translation, and the navigation inset.
    val sunk = corner + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val accent = colors.accent
    val fold = remember(collapse, isLtr, accent, live) {
        BarFold(
            count = 1,
            isLtr = isLtr,
            accent = accent,
            progress = { collapse?.progress ?: 0f },
            anchor = { 0f },
            marked = { 0f },
            docked = true,
            away = !live
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = corner.toPx() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    // What is on the bar rides its start edge as it folds, and the button, which
                    // stands in from that edge, closes up to it until it is in the middle of the
                    // bubble.
                    val bubble = FabDiameter.toPx()
                    val closeUp = DockedBackInset.toPx() - (bubble - BackButtonSize.toPx()) / 2f
                    val along = with(fold) { glassStart(size.width) } - closeUp * fold.lowered
                    // In from the end, as the page comes in from there, once the tabs have gone
                    // the other way; and back out that way ahead of them.
                    val shown = smoothstep(SwapBackStart, SwapBackShown, swap())
                    alpha = shown
                    val across = along + SwapSlide.toPx() * (1f - shown)
                    translationX = if (isLtr) across else -across
                    // And up, to the bubble, which stands a little higher than the button does.
                    // On the bounce the bar rises, and what is on it rides half of that.
                    val buttonMiddle = DockedRowPadding.toPx() + BackButtonSize.toPx() / 2f
                    val bubbleMiddle = size.height - sunk.toPx() - DockedBubbleLift.toPx() - bubble / 2f
                    translationY = (bubbleMiddle - buttonMiddle) * fold.lowered -
                        with(fold) { rise() } / 2f
                }
                .padding(
                    start = DockedBackInset,
                    end = DockedBackInset,
                    top = DockedRowPadding,
                    bottom = DockedRowPadding + sunk
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BackBarButton(onBack, colors, fold)
            Text(
                text = title,
                color = colors.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        alpha = 1f - smoothstep(0f, BackTitleFadeEnd, fold.fraction)
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .padding(horizontal = 12.dp)
            )
            // Balances the back button so the title is centred across the bar.
            Spacer(Modifier.size(BackButtonSize))
        }
        // The whole bubble, where the button on it is a little smaller than it.
        FoldedBarButton(
            fold = fold,
            description = "Back",
            actionLabel = "Go back",
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = BarHorizontalPadding)
                // Lifted and not padded, which would count toward the size of the bar: this
                // bar is lower than the bubble stands, so the bubble's top is above its own.
                .offset(y = -(sunk + DockedBubbleLift)),
            onClick = onBack
        )
    }
}

/**
 * What the docked bar's surface is made of: glass, or the plain fill it has without, with corners
 * that round up to the bubble's as the bar folds. The same for the bar's row of tabs and for its
 * back mode, which are one bar.
 */
private fun Modifier.dockedBarSurface(
    fold: BarFold,
    corner: Dp,
    colors: GlassBottomBarColors,
    backdrop: Backdrop?,
    frosted: Boolean,
    effects: com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects
): Modifier {
    // Uniform, not top-only, and this is the fix for the wedges that showed at both ends of the
    // bar. The refraction shader picks one corner radius for the whole shape and -- because it
    // tests the raw shader coordinate, which is never negative -- the one it picks is always the
    // bottom-right. The bar is pushed down by this radius so the bottom rounding is off the screen.
    val shape = RoundedCornerShape(corner)
    return if (frosted && backdrop != null) {
        // This is where "the docked bar does not look like liquid glass" came from. It had no lens
        // and no highlight -- 16dp of blur under a 0.55 tint, which is a sheet of frosted plastic:
        // nothing bends at the rim, nothing catches a light along the edge, and the tint was heavy
        // enough to bury what little was showing through.
        drawBackdrop(
            backdrop = backdrop,
            // Out, the bar's own corners. Folding, they round up to the bubble's as the bar comes
            // down to its height, so that it is a capsule by the time it is that low and a circle
            // at the end.
            shape = {
                val lowered = fold.lowered
                if (lowered == 0f) {
                    shape
                } else {
                    RoundedCornerShape(corner + (FabDiameter / 2 - corner) * lowered)
                }
            },
            effects = {
                vibrancy()
                blur(effects.blurRadiusDp.dp.toPx())
                lens(
                    // Capped at the corner radius. The shader's gradient field has a 45-degree
                    // discontinuity that starts one corner-radius in from each end; keeping the
                    // refracted band no deeper than that keeps the seam out of it. The floating
                    // bar needs no such cap because a capsule's radius is half its height, which
                    // puts the seam outside the shape entirely.
                    refractionHeight = minOf(
                        effects.refractionHeightDp,
                        effects.dockedCornerDp
                    ).dp.toPx(),
                    refractionAmount = effects.refractionAmountDp.dp.toPx(),
                    depthEffect = effects.depthEffect,
                    chromaticAberration = effects.dispersion
                )
            },
            highlight = { Highlight.Default },
            shadow = {
                Shadow.Default.copy(
                    color = Color.Black.copy(if (colors.isLightTheme) 0.06f else 0.12f)
                )
            },
            // Still tinted, just not opaquely: a bar is read against whatever scrolls under it,
            // and clear glass leaves the labels competing with the content.
            onDrawSurface = { drawRect(colors.glassWash(effects)) }
        )
    } else {
        // Drawn, where it used to be a clip and a fill, so that its corners can round up with the
        // fold without anything being composed again.
        drawBehind {
            val radius = (corner + (FabDiameter / 2 - corner) * fold.lowered).toPx()
            drawRoundRect(colors.container, cornerRadius = CornerRadius(radius))
        }
    }
}

/**
 * The settings button, anchored by its caller ([GlassBarScaffold]) to a fixed spot near the
 * screen's end edge rather than floating freely -- [HorizontalFloatingToolbarAsScaffoldFabSample]'s
 * Scaffold `FabPosition.End` style, where [GlassBottomBar] grows and shrinks to this FAB's left
 * instead of the two sharing a Row that would carry the FAB along as the bar's width changes.
 */
@Composable
private fun SettingsFab(
    onClick: () -> Unit,
    colors: GlassBottomBarColors,
    backdrop: Backdrop?,
    isBlurEnabled: Boolean,
    effects: com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects,
    /** Settings is the screen showing: tinted with the accent like a selected tab. */
    selected: Boolean = false,
    /** Degrees to turn the gear, read in its graphics layer. */
    spin: () -> Float = { 0f },
    modifier: Modifier = Modifier
) {
    val frosted = backdrop != null && isBlurEnabled
    val selection by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "settingsFabSelection"
    )
    val selectionTint = colors.accent.copy(alpha = if (colors.isLightTheme) 0.20f else 0.26f)
    val iconColor by animateColorAsState(
        targetValue = if (selected) colors.accent else colors.onSurface,
        animationSpec = tween(durationMillis = 220),
        label = "settingsFabIcon"
    )

    FloatingActionButton(
        onClick = onClick,
        modifier = modifier
            .then(
                if (frosted) {
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { CircleShape },
                        effects = {
                            vibrancy()
                            blur(effects.blurRadiusDp.dp.toPx())
                            lens(
                                refractionHeight = effects.refractionHeightDp.dp.toPx(),
                                refractionAmount = effects.refractionAmountDp.dp.toPx(),
                                depthEffect = effects.depthEffect,
                                chromaticAberration = effects.dispersion
                            )
                        },
                        highlight = { Highlight.Default },
                        shadow = {
                            Shadow.Default.copy(
                                color = Color.Black.copy(if (colors.isLightTheme) 0.06f else 0.12f)
                            )
                        },
                        onDrawSurface = {
                            drawRect(colors.glassWash(effects))
                            drawRect(selectionTint, alpha = selection)
                        }
                    )
                } else {
                    Modifier
                }
            ),
        containerColor = if (frosted) Color.Transparent
            else lerp(colors.container, selectionTint.compositeOver(colors.container), selection),
        contentColor = iconColor,
        shape = CircleShape,
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
    ) {
        Text(
            text = com.elitedarkkaiser.redmagic.ui.Icons.SETTINGS,
            modifier = Modifier.graphicsLayer { rotationZ = spin() },
            fontSize = 19.sp,
            fontFamily = faSolid(),
            lineHeight = 19.sp,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Sized to its own content ([IntrinsicSize.Min], set inside [FloatingGlassBottomBar]) rather than
 * filling the width itself, so it grows and shrinks purely by its left edge moving while its
 * caller ([GlassBarScaffold]) pins its right edge a fixed distance left of [SettingsFab] -- the
 * style [HorizontalFloatingToolbarAsScaffoldFabSample] shows, a toolbar that grows toward a FAB
 * anchored at a fixed screen position rather than the two re-centering together as one block.
 */
@Composable
private fun GlassBottomBar(
    tabs: List<GlassBottomBarTab>,
    selectedIndex: () -> Int,
    onSelected: (Int) -> Unit,
    colors: GlassBottomBarColors,
    backdrop: Backdrop?,
    isBlurEnabled: Boolean,
    effects: com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects,
    collapse: BarCollapseState,
    modifier: Modifier = Modifier,
    onExpand: () -> Unit = {},
    isOnSettings: () -> Boolean = { false },
    /** A page is open over the tabs: nothing on the row is to be pressed (see [BarFold.away]). */
    away: Boolean = false,
    /**
     * A page's back bar is drawing the surface, in this one's place or on its way to or from it,
     * and this row is not to draw its own under it.
     */
    handedOff: () -> Boolean = { false }
) {
    val hasGlassPill = isBlurEnabled && backdrop != null
    FloatingGlassBottomBar(
        modifier = modifier.padding(start = BarHorizontalPadding),
        selectedIndex = selectedIndex,
        onSelected = onSelected,
        showIndicator = { !isOnSettings() },
        away = away,
        handedOff = handedOff,
        collapse = collapse,
        onExpand = onExpand,
        tabsCount = tabs.size,
        backdrop = backdrop,
        isBlurEnabled = isBlurEnabled,
        colors = colors,
        effects = effects
    ) {
        tabs.forEachIndexed { index, tab ->
            val isSelected = !isOnSettings() && selectedIndex() == index
            // One colour for every tab, and the accent comes from somewhere else entirely.
            val itemColor by animateColorAsState(
                targetValue = if (isSelected && !hasGlassPill) {
                    colors.accent
                } else {
                    colors.onSurfaceVariant.copy(alpha = 0.75f)
                },
                animationSpec = tween(durationMillis = 220),
                label = "barItemColor"
            )
            FloatingGlassBottomBarItem(
                onClick = { onSelected(index) },
                selected = isSelected,
                label = tab.label,
                index = index,
                // The glass pill above is the indicator whenever the bar is glass. Without it --
                // blur switched off in Settings, or an API below 33 -- the fallback row drew no
                // indicator at all, and the selected tab was marked by nothing but its text
                // colour. This is that missing pill.
                pill = if (!hasGlassPill && isSelected) {
                    colors.accent.copy(alpha = 0.22f)
                } else {
                    null
                }
            ) {
                FloatingGlassBottomBarIcon(
                    selected = isSelected,
                    glyph = tab.glyph,
                    color = itemColor,
                    index = index
                )
                // Not bolded on selection either: a tab that thickens is a second selection
                // marker competing with the pill, and it makes the refracted copy disagree with
                // the recorded one mid-drag.
                FloatingGlassBottomBarLabel(tab.label, itemColor, index = index)
            }
        }
    }
}

@Composable
private fun RowScope.FloatingGlassBottomBarItem(
    onClick: () -> Unit,
    selected: Boolean = false,
    label: String,
    modifier: Modifier = Modifier,
    /** Where this tab is in the row, which is what places it in the bar's fold. */
    index: Int = 0,
    /** A capsule drawn behind this tab, for the bar that has no glass pill of its own. */
    pill: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scale = LocalFloatingBottomBarTabScale.current
    val fold = LocalBarFold.current
    // Folded, a tab is not a button. It is still standing where the fold put it, wider than the
    // bubble and for the most part drawn clear, and left pressable it takes presses meant for
    // the bubble and for whatever on the screen is showing beside it. Taken off rather than
    // switched off: a button that is only disabled still stops a press from going any further.
    val pressable = fold == null || !(fold.folded || fold.away)
    Column(
        modifier
            .defaultMinSize(minWidth = LocalFloatingBottomBarItemMinWidth.current)
            .then(
                if (fold != null) {
                    // Ahead of the click target in the chain, so a tab is pressed where it is
                    // drawn. Moving and fading are two layers, not one: drawn without hardware
                    // (as the tests draw it), a layer that is both moved and faded is cut to
                    // where it stood before the move.
                    Modifier
                        .graphicsLayer {
                            translationX = with(fold) { shift(index.toFloat(), size.width) }
                        }
                        .graphicsLayer {
                            val gone = fold.gone(index, fold.fraction)
                            if (gone > 0f) {
                                alpha = 1f - gone
                                val shrunk = lerp(1f, FadingTabScale, gone)
                                scaleX = shrunk
                                scaleY = shrunk
                                // A tab is an icon over a label with nothing overlapping, so its
                                // alpha goes on each of them, not through an offscreen buffer.
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            }
                        }
                } else {
                    Modifier
                }
            )
            .then(
                if (pill != null) {
                    // Drawn rather than clipped and filled: it has to fade with the fold, and a
                    // clip here would crop the tab's own icon and label.
                    Modifier.drawBehind {
                        val shown = if (fold == null) 1f else 1f - smoothstep(0f, PillFadeEnd, fold.fraction)
                        if (shown > 0f) {
                            // As wide as the room its tab has left, so it keeps clear of the
                            // bar's edge and of the tabs beside it as they close up.
                            val width = if (fold == null) size.width else size.width * with(fold) { squeeze(size.width) }
                            drawRoundRect(
                                color = pill,
                                topLeft = Offset((size.width - width) / 2f, 0f),
                                size = Size(width, size.height),
                                cornerRadius = CornerRadius(size.minDimension / 2f),
                                alpha = shown
                            )
                        }
                    }
                } else {
                    Modifier
                }
            )
            // NPatch clips the item to CircleShape here. With indication = null and no
            // background on this Column it draws nothing, so the clip's only real effect is
            // cropping the tab's own icon/label — which is what cut the widest label off once
            // the drag scale-up (1.2x) pushed it toward the edges. Dropping it is visually
            // identical and leaves the label room to render.
            .clearAndSetSemantics {
                if (pressable) {
                    this.selected = selected
                    contentDescription = label
                }
            }
            .then(
                if (pressable) {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Tab,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .fillMaxHeight()
            .weight(1f)
            .graphicsLayer {
                val scale = scale()
                scaleX = scale
                scaleY = scale
            },
        verticalArrangement = Arrangement.spacedBy(TabLabelGap, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}

/**
 * The floating bar in glass.
 *
 * Three things stacked in one slot: the glass surface, the tabs on it, and the pill that marks the
 * selected one. They are siblings rather than the tabs sitting inside the surface, because the
 * surface is the only one of them that changes size when the bar folds (see [foldedSurface] and
 * [BarFold]); the tabs keep their layout and are moved and faded where they stand.
 */
@Composable
private fun FloatingGlassBottomBar(
    modifier: Modifier = Modifier,
    selectedIndex: () -> Int,
    onSelected: (index: Int) -> Unit,
    backdrop: Backdrop?,
    tabsCount: Int,
    colors: GlassBottomBarColors,
    effects: com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects,
    collapse: BarCollapseState,
    onExpand: () -> Unit = {},
    isBlurEnabled: Boolean = true,
    /** False while no tab is the screen showing (Settings): the pill fades out. */
    showIndicator: () -> Boolean = { true },
    away: Boolean = false,
    handedOff: () -> Boolean = { false },
    content: @Composable RowScope.() -> Unit
) {
    if (!isBlurEnabled || backdrop == null) {
        FloatingGlassBottomBarFallback(
            modifier = modifier,
            containerColor = colors.container,
            accentColor = colors.accent,
            selectedIndex = selectedIndex,
            tabsCount = tabsCount,
            collapse = collapse,
            onExpand = onExpand,
            away = away,
            handedOff = handedOff,
            content = content
        )
        return
    }

    val isInLightTheme = colors.isLightTheme
    val accentColor = colors.accent
    val containerColor = colors.glassWash(effects)

    val tabsBackdrop = rememberLayerBackdrop()
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()

    var tabWidthPx by remember { mutableFloatStateOf(0f) }
    var totalWidthPx by remember { mutableFloatStateOf(0f) }

    val offsetAnimation = remember { Animatable(0f) }
    val panelOffset by remember(density) {
        derivedStateOf {
            if (totalWidthPx == 0f) {
                0f
            } else {
                val fraction = (offsetAnimation.value / totalWidthPx).fastCoerceIn(-1f, 1f)
                with(density) {
                    FloatingBottomBarHorizontalPadding.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }
    }

    var currentIndex by remember(selectedIndex) { mutableIntStateOf(selectedIndex()) }
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (showIndicator()) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "barIndicatorAlpha"
    )

    class DampedDragAnimationHolder {
        var instance: DampedDragAnimation? = null
    }

    val holder = remember { DampedDragAnimationHolder() }
    val dampedDragAnimation = remember(animationScope, tabsCount, density, isLtr) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = selectedIndex().toFloat(),
            valueRange = 0f..(tabsCount - 1).toFloat(),
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 78f / 56f,
            canDrag = { offset ->
                val anim = holder.instance ?: return@DampedDragAnimation true
                if (tabWidthPx == 0f) return@DampedDragAnimation false

                val currentValue = anim.value
                val indicatorX = currentValue * tabWidthPx
                val padding = with(density) { FloatingBottomBarHorizontalPadding.toPx() }
                val globalTouchX = if (isLtr) {
                    padding + indicatorX + offset.x
                } else {
                    totalWidthPx - padding - tabWidthPx - indicatorX + offset.x
                }
                globalTouchX in 0f..totalWidthPx
            },
            onDragStarted = {},
            onDragStopped = {
                val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                currentIndex = targetIndex
                animateToValue(targetIndex.toFloat())
                animationScope.launch {
                    offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                }
            },
            onDrag = { _, dragAmount ->
                if (tabWidthPx > 0) {
                    updateValue(
                        (targetValue + dragAmount.x / tabWidthPx * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            }
        ).also { holder.instance = it }
    }

    LaunchedEffect(selectedIndex) {
        snapshotFlow { selectedIndex() }.collectLatest { currentIndex = it }
    }
    LaunchedEffect(dampedDragAnimation) {
        snapshotFlow { currentIndex }.drop(1).collectLatest { index ->
            dampedDragAnimation.animateToValue(index.toFloat())
            onSelected(index)
        }
    }

    val interactiveHighlight = remember(animationScope, tabWidthPx) {
        InteractiveHighlight(
            animationScope = animationScope,
            position = { size, _ ->
                Offset(
                    if (isLtr) (dampedDragAnimation.value + 0.5f) * tabWidthPx + panelOffset
                    else size.width - (dampedDragAnimation.value + 0.5f) * tabWidthPx + panelOffset,
                    size.height / 2f
                )
            }
        )
    }

    // The pill is the anchor: the bar folds down to whichever tab the pill is on, and follows it if
    // it is moved part way through.
    val fold = remember(collapse, tabsCount, isLtr, accentColor, dampedDragAnimation, away) {
        BarFold(
            count = tabsCount,
            isLtr = isLtr,
            accent = accentColor,
            progress = { collapse.progress },
            anchor = { dampedDragAnimation.value },
            marked = { indicatorAlpha },
            away = away
        )
    }

    Box(
        modifier = modifier.width(IntrinsicSize.Min),
        contentAlignment = Alignment.CenterStart
    ) {
        // The glass. Nothing inside it: it is the one piece of the bar the fold re-measures, and
        // tabs inside it would be re-measured, and clipped to it, along with it.
        Box(
            Modifier
                .matchParentSize()
                .foldedSurface { collapse.progress }
                .graphicsLayer {
                    translationX = panelOffset
                    // While a page's back bar is taking this one's place, or giving it back, the
                    // surface seen is that bar's, drawn where this one would be. Two panes of
                    // glass over the one spot would show as one that is twice as dark.
                    alpha = if (handedOff()) 0f else 1f
                }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        if (isBlurEnabled) {
                            vibrancy()
                            blur(effects.blurRadiusDp.dp.toPx())
                            lens(
                                refractionHeight = effects.refractionHeightDp.dp.toPx(),
                                refractionAmount = effects.refractionAmountDp.dp.toPx(),
                                depthEffect = effects.depthEffect,
                                chromaticAberration = effects.dispersion
                            )
                        }
                    },
                    highlight = {
                        Highlight.Default.copy(alpha = if (isBlurEnabled) 1f else 0f)
                    },
                    shadow = {
                        Shadow.Default.copy(
                            color = Color.Black.copy(if (isInLightTheme) 0.06f else 0.12f),
                        )
                    },
                    layerBlock = {
                        // Against the bar's full width rather than this surface's own, which the
                        // fold changes: the swell under a press is the same few dp at any size.
                        if (isBlurEnabled && totalWidthPx > 0f) {
                            val progress = dampedDragAnimation.pressProgress
                            val scale = lerp(1f, 1f + 16.dp.toPx() / totalWidthPx, progress)
                            scaleX = scale
                            scaleY = scale
                        }
                    },
                    onDrawSurface = { drawRect(containerColor) }
                )
                .then(if (isBlurEnabled) interactiveHighlight.modifier else Modifier)
        )

        CompositionLocalProvider(LocalBarFold provides fold) {
        Row(
            Modifier
                .clearAndSetSemantics {}
                .onGloballyPositioned { coords ->
                    totalWidthPx = coords.size.width.toFloat()
                    val contentWidthPx = totalWidthPx - with(density) { FloatingBottomBarHorizontalPadding.toPx() * 2f }
                    tabWidthPx = contentWidthPx / tabsCount
                }
                .graphicsLayer {
                    translationX = panelOffset
                    // The glass swells a little under a press, and the tabs on it swell with it.
                    if (isBlurEnabled && totalWidthPx > 0f) {
                        val progress = dampedDragAnimation.pressProgress
                        val scale = lerp(1f, 1f + 16.dp.toPx() / totalWidthPx, progress)
                        scaleX = scale
                        scaleY = scale
                    }
                }
                .height(64.dp)
                .padding(horizontal = FloatingBottomBarHorizontalPadding, vertical = FloatingBottomBarVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )

        CompositionLocalProvider(
            LocalFloatingBottomBarTabScale provides {
                if (isBlurEnabled) lerp(1f, 1.2f, dampedDragAnimation.pressProgress) else 1f
            }
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {}
                    .semantics { invisibleToUser() }
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .graphicsLayer { translationX = panelOffset }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { CircleShape },
                        effects = {
                            if (isBlurEnabled) {
                                val progress = dampedDragAnimation.pressProgress
                                vibrancy()
                                blur(effects.blurRadiusDp.dp.toPx())
                                lens(
                                    refractionHeight = effects.refractionHeightDp.dp.toPx() * progress,
                                    refractionAmount = effects.refractionAmountDp.dp.toPx() * progress,
                                    depthEffect = effects.depthEffect,
                                    chromaticAberration = effects.dispersion
                                )
                            }
                        },
                        highlight = {
                            Highlight.Default.copy(alpha = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f)
                        },
                        onDrawSurface = { drawRect(containerColor) }
                    )
                    .then(if (isBlurEnabled) interactiveHighlight.modifier else Modifier)
                    .height(56.dp)
                    .padding(horizontal = FloatingBottomBarHorizontalPadding)
                    // Every tab in accent, and this row is the one the pill refracts -- it is
                    // drawn at alpha 0 and exists only to be recorded into tabsBackdrop. So what
                    // the pill shows is an accent-coloured copy of whatever tab it is over, which
                    // is the tab lighting up as the pill is dragged across it.
                    .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
        }

        if (tabWidthPx > 0f) {
            Box(
                Modifier
                    .padding(horizontal = FloatingBottomBarHorizontalPadding)
                    .graphicsLayer {
                        val contentWidth = totalWidthPx - with(density) { FloatingBottomBarHorizontalPadding.toPx() * 2f }
                        val singleTabWidth = contentWidth / tabsCount
                        val progressOffset = dampedDragAnimation.value * singleTabWidth

                        // Carried along by the fold with the tab it is on, and gone early in it:
                        // folded, the bar is down to one tab and has nothing left to tell apart.
                        translationX = (if (isLtr) progressOffset else -progressOffset) + panelOffset +
                            with(fold) { shift(dampedDragAnimation.value, singleTabWidth) }
                        // Back to full while a finger is on it, so a drag out of Settings shows.
                        alpha = maxOf(indicatorAlpha, dampedDragAnimation.pressProgress) *
                            (1f - smoothstep(0f, PillFadeEnd, fold.fraction))
                        // Folded, the pill is clear and wider than the bubble it would be
                        // under, and a press on what shows of it either side would start a
                        // drag nobody can see. So it waits where no press can land: below the
                        // bottom of the screen, which the bar is never as far from as it is
                        // wide. Moved and not taken out, so it keeps its glass and comes back
                        // without having to be built again.
                        //
                        // The same while no tab is the screen showing (Settings is open). The
                        // pill is clear then and still lying over the tab that was left, where
                        // it took the press that means "back to that tab" and did nothing with
                        // it: a pill let go where it was picked up has no change to report. A
                        // finger already on it keeps it, so a drag out of Settings still works.
                        val unseen = indicatorAlpha == 0f && dampedDragAnimation.pressProgress == 0f
                        if (fold.folded || unseen || fold.away) translationY = totalWidthPx
                    }
                    .then(if (isBlurEnabled) interactiveHighlight.gestureModifier else Modifier)
                    .then(dampedDragAnimation.modifier)
                    .drawBackdrop(
                        backdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop),
                        shape = { CircleShape },
                        effects = {
                            if (isBlurEnabled) {
                                val progress = dampedDragAnimation.pressProgress
                                lens(10.dp.toPx() * progress, 14.dp.toPx() * progress, true)
                            }
                        },
                        highlight = {
                            Highlight.Default.copy(alpha = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f)
                        },
                        shadow = { Shadow(alpha = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f) },
                        innerShadow = {
                            InnerShadow(
                                radius = 8.dp * dampedDragAnimation.pressProgress,
                                alpha = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f
                            )
                        },
                        layerBlock = {
                            if (isBlurEnabled) {
                                scaleX = dampedDragAnimation.scaleX
                                scaleY = dampedDragAnimation.scaleY
                                val velocity = dampedDragAnimation.velocity / 10f
                                scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                                scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                            }
                            // As wide as the room its tab has left in the fold. Here and not on
                            // a layer outside: this is the one scale the glass corrects for.
                            scaleX *= with(fold) { squeeze(size.width) }
                        },
                        onDrawSurface = {
                            val progress = if (isBlurEnabled) dampedDragAnimation.pressProgress else 0f
                            // Accent-tinted rather than the neutral white/black wash it was. This
                            // pill is the only thing on the bar that marks the selection, and a
                            // 10% white wash over a blurred dark surface is a change you have to
                            // go looking for -- which is exactly what was reported.
                            drawRect(
                                color = accentColor.copy(alpha = if (isInLightTheme) 0.20f else 0.26f),
                                alpha = 1f - progress
                            )
                            drawRect(Color.Black.copy(alpha = 0.03f * progress))
                        }
                    )
                    .height(56.dp)
                    .width(
                        with(density) {
                            ((totalWidthPx - FloatingBottomBarHorizontalPadding.toPx() * 2f) / tabsCount).toDp()
                        }
                    )
            )
        }

        FoldedBarButton(fold, "Tabs", "Show tabs", Modifier.align(Alignment.CenterEnd)) {
            collapse.settle(collapsed = false)
            onExpand()
        }
    }
}

/**
 * The floating bar without glass: blur switched off in Settings, or an API below 33. The same
 * three pieces as the glass bar and the same fold, with a plain surface for the glass and each
 * tab drawing its own pill.
 */
@Composable
private fun FloatingGlassBottomBarFallback(
    modifier: Modifier = Modifier,
    containerColor: Color,
    accentColor: Color,
    selectedIndex: () -> Int,
    tabsCount: Int,
    collapse: BarCollapseState,
    onExpand: () -> Unit,
    away: Boolean = false,
    handedOff: () -> Boolean = { false },
    content: @Composable RowScope.() -> Unit
) {
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    // The tab the bar folds down to. Animated, so a change of tab part way through a fold slides
    // the bar over to the new one instead of jumping to it.
    val anchor = animateFloatAsState(
        targetValue = selectedIndex().toFloat(),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "barFoldAnchor"
    )
    val fold = remember(collapse, tabsCount, isLtr, accentColor, anchor, away) {
        BarFold(
            count = tabsCount,
            isLtr = isLtr,
            accent = accentColor,
            progress = { collapse.progress },
            anchor = { anchor.value },
            // The selected tab is already drawn in the accent here; there is nothing to add.
            marked = { 0f },
            away = away
        )
    }
    Box(
        modifier = modifier.width(IntrinsicSize.Min),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .matchParentSize()
                .foldedSurface { collapse.progress }
                // Not drawn while a page's back bar is drawing it instead (see the glass bar).
                .graphicsLayer { alpha = if (handedOff()) 0f else 1f }
                .background(containerColor.copy(alpha = 0.94f), CircleShape)
        )
        CompositionLocalProvider(LocalBarFold provides fold) {
            Row(
                modifier = Modifier
                    .height(64.dp)
                    .padding(
                        horizontal = FloatingBottomBarHorizontalPadding,
                        vertical = FloatingBottomBarVerticalPadding
                    ),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }
        FoldedBarButton(fold, "Tabs", "Show tabs", Modifier.align(Alignment.CenterEnd)) {
            collapse.settle(collapsed = false)
            onExpand()
        }
    }
}

/**
 * While a bar is folded, the bubble that is left of it is one button. On the tab bar pressing it
 * brings the bar back out, and it takes over at the moment the tabs stop being buttons themselves
 * ([BarFold.folded]), so at any point in the fold there is one answer to what a press does. On the
 * back bar it is the back button, grown to the size of the bubble it is in.
 */
@Composable
private fun FoldedBarButton(
    fold: BarFold,
    /** What the bubble is and what pressing it does, for a screen reader. */
    description: String,
    actionLabel: String,
    /** Where in the bar's slot the bubble is. */
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    if (!fold.folded || fold.away) return
    Box(
        modifier
            .size(FabDiameter)
            .clip(CircleShape)
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = null,
                indication = null,
                onClickLabel = actionLabel,
                role = Role.Button,
                onClick = onClick
            )
    )
}

/**
 * The tab's Font Awesome glyph, drawn as text rather than as a vector.
 *
 * The bar took ImageVectors, which meant every icon in it had to exist as one -- the Software tab's
 * had to be hand-authored as paths because the Material set has nothing like it. Text in the icon
 * font is the same mechanism the rest of the app's icons already use, so there is one place icons
 * come from instead of two.
 */
@Composable
private fun FloatingGlassBottomBarIcon(
    selected: Boolean,
    glyph: String,
    color: Color,
    /** Where this icon's tab is in the row. */
    index: Int = 0
) {
    val fold = LocalBarFold.current
    Text(
        text = glyph,
        color = foldedTabColor(color, index),
        fontSize = TabIconSize,
        fontFamily = faSolid(),
        // Off, or the font's own line spacing pads the glyph away from the label below it.
        lineHeight = TabIconSize,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .size(TabIconBox)
            .then(
                if (fold != null) {
                    // Down to the middle of the bar, and there by the time the label has gone:
                    // by half of what the label under it took up, and by the slack in its own
                    // box, which holds the glyph at the top. That last part is what puts it level
                    // with the Settings button's gear once the two are side by side.
                    Modifier.graphicsLayer {
                        val drop = (TabLabelGap.toPx() + TabLabelLineHeight.toPx()) / 2f +
                            (TabIconBox.toPx() - TabIconSize.toPx()) / 2f
                        translationY = drop * smoothstep(0f, IconSettleEnd, fold.fraction)
                    }
                } else {
                    Modifier
                }
            )
    )
}

/**
 * [color] for the tab at [index], on its way to the accent if that is the tab the bar is folding
 * down to.
 *
 * On the glass bar the selected tab gets its accent from the pill over it, and the fold takes the
 * pill away. So as the pill goes, the tab under it takes the accent for itself. Only ever off
 * [color] for that one tab, and only moving over the first part of the fold, so this recomposes
 * one tab for a few frames and nothing the rest of the time.
 */
@Composable
private fun foldedTabColor(color: Color, index: Int): Color {
    val fold = LocalBarFold.current ?: return color
    val accented by remember(fold, index) {
        derivedStateOf {
            smoothstep(0f, AnchorAccentEnd, fold.fraction) * fold.anchorness(index) * fold.marked()
        }
    }
    return if (accented == 0f) color else lerp(color, fold.accent, accented)
}

/** The icon face, resolved once per composition tree. */
@Composable
private fun faSolid(): FontFamily = remember {
    FontFamily(Font(com.elitedarkkaiser.redmagic.R.font.fa_solid_900))
}

@Composable
private fun FloatingGlassBottomBarLabel(label: String, color: Color, bold: Boolean = false, index: Int = 0) {
    val fold = LocalBarFold.current
    BasicText(
        text = label,
        modifier = if (fold != null) {
            Modifier.graphicsLayer {
                alpha = 1f - smoothstep(0f, LabelFadeEnd, fold.fraction)
                // Text free to draw past its own bounds (see overflow below) must not be faded
                // through an offscreen buffer, which is cut to those bounds.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        } else {
            Modifier
        },
        style = TextStyle(
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            // NPatch's own 11sp. It was dropped to 10sp when this bar carried five tabs: they
            // narrowed below 76dp, and tab content scales to 1.2x while dragging
            // (LocalFloatingBottomBarTabScale), so "Hardware" outgrew its tab mid-drag. At three
            // they are back to full width and the label fits.
            fontSize = 11.sp,
            lineHeight = TabLabelLineHeight,
            color = foldedTabColor(color, index)
        ),
        maxLines = 1,
        softWrap = false,
        // NPatch's value: the label must be free to draw past its own bounds, otherwise the
        // drag scale-up crops it ("text gets cut out" while dragging).
        overflow = TextOverflow.Visible
    )
}

private class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
    val canDrag: (Offset) -> Boolean = { true },
    val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit,
    val onDragStopped: DampedDragAnimation.() -> Unit,
    val onDrag: DampedDragAnimation.(size: IntSize, dragAmount: Offset) -> Unit,
) {
    private val valueAnimationSpec = spring(1f, 1000f, visibilityThreshold)
    private val velocityAnimationSpec = spring(0.5f, 300f, visibilityThreshold * 10f)
    private val pressProgressAnimationSpec = spring(1f, 1000f, 0.001f)
    private val scaleXAnimationSpec = spring(0.6f, 250f, 0.001f)
    private val scaleYAnimationSpec = spring(0.7f, 250f, 0.001f)

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation = Animatable(0f, 5f)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(initialScale, 0.001f)
    private val scaleYAnimation = Animatable(initialScale, 0.001f)
    private val mutatorMutex = MutatorMutex()
    private val velocityTracker = VelocityTracker()

    val value: Float get() = valueAnimation.value
    val targetValue: Float get() = valueAnimation.targetValue
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    val modifier: Modifier = Modifier.pointerInput(Unit) {
        inspectDragGestures(
            onDragStart = { down ->
                onDragStarted(down.position)
                press()
            },
            onDragEnd = {
                onDragStopped()
                release()
            },
            onDragCancel = {
                onDragStopped()
                release()
            }
        ) { change, dragAmount ->
            val position = change.position
            val previousPosition = change.previousPosition
            if (canDrag(position) && canDrag(previousPosition)) {
                onDrag(size, dragAmount)
            }
        }
    }

    fun press() {
        velocityTracker.resetTracking()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYAnimationSpec) }
        }
    }

    fun release() {
        animationScope.launch {
            awaitFrame()
            if (value != targetValue) {
                val threshold = (valueRange.endInclusive - valueRange.start) * 0.025f
                snapshotFlow { valueAnimation.value }
                    .filter { abs(it - valueAnimation.targetValue) < threshold }
                    .first()
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXAnimationSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYAnimationSpec) }
        }
    }

    fun updateValue(value: Float) {
        val targetValue = value.coerceIn(valueRange)
        animationScope.launch {
            launch { valueAnimation.animateTo(targetValue, valueAnimationSpec) { updateVelocity() } }
        }
    }

    fun animateToValue(value: Float) {
        animationScope.launch {
            mutatorMutex.mutate {
                press()
                val targetValue = value.coerceIn(valueRange)
                launch { valueAnimation.animateTo(targetValue, valueAnimationSpec) }
                if (velocity != 0f) {
                    launch { velocityAnimation.animateTo(0f, velocityAnimationSpec) }
                }
                release()
            }
        }
    }

    private fun updateVelocity() {
        velocityTracker.addPosition(
            System.currentTimeMillis(),
            Offset(value, 0f)
        )
        val targetVelocity = velocityTracker.calculateVelocity().x / (valueRange.endInclusive - valueRange.start)
        animationScope.launch { velocityAnimation.animateTo(targetVelocity, velocityAnimationSpec) }
    }
}

@SuppressLint("NewApi")
private class InteractiveHighlight(
    val animationScope: CoroutineScope,
    val position: (size: Size, offset: Offset) -> Offset = { _, offset -> offset }
) {
    private val pressProgressAnimationSpec = spring(0.5f, 300f, 0.001f)
    private val positionAnimationSpec = spring(0.5f, 300f, Offset.VisibilityThreshold)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val positionAnimation = Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)

    private var startPosition = Offset.Zero
    val offset: Offset get() = positionAnimation.value - startPosition

    private val shader = RuntimeShader(
        """
        uniform float2 size;
        layout(color) uniform half4 color;
        uniform float radius;
        uniform float2 position;

        half4 main(float2 coord) {
            float dist = distance(coord, position);
            float intensity = smoothstep(radius, radius * 0.5, dist);
            return color * intensity;
        }"""
    )

    val modifier: Modifier = Modifier.drawWithContent {
        val progress = pressProgressAnimation.value
        if (progress > 0f) {
            drawRect(
                Color.White.copy(0.06f * progress),
                blendMode = BlendMode.Plus
            )
            shader.apply {
                val position = position(size, positionAnimation.value)
                setFloatUniform("size", size.width, size.height)
                setColorUniform("color", Color.White.copy(0.12f * progress).toArgb())
                setFloatUniform("radius", size.minDimension * 1.2f)
                setFloatUniform(
                    "position",
                    position.x.fastCoerceIn(0f, size.width),
                    position.y.fastCoerceIn(0f, size.height)
                )
            }
            drawRect(
                ShaderBrush(shader),
                blendMode = BlendMode.Plus
            )
        }
        drawContent()
    }

    val gestureModifier: Modifier = Modifier.pointerInput(animationScope) {
        inspectDragGestures(
            onDragStart = { down ->
                startPosition = down.position
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(1f, pressProgressAnimationSpec) }
                    launch { positionAnimation.snapTo(startPosition) }
                }
            },
            onDragEnd = {
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                    launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
                }
            },
            onDragCancel = {
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(0f, pressProgressAnimationSpec) }
                    launch { positionAnimation.animateTo(startPosition, positionAnimationSpec) }
                }
            }
        ) { change, _ ->
            animationScope.launch { positionAnimation.snapTo(change.position) }
        }
    }
}

private suspend fun PointerInputScope.inspectDragGestures(
    onDragStart: (down: PointerInputChange) -> Unit = {},
    onDragEnd: (change: PointerInputChange) -> Unit = {},
    onDragCancel: () -> Unit = {},
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit
) {
    awaitEachGesture {
        val initialDown = awaitFirstDown(false, PointerEventPass.Initial)
        val down = awaitFirstDown(false)

        onDragStart(down)
        onDrag(initialDown, Offset.Zero)
        val upEvent = drag(
            pointerId = initialDown.id,
            onDrag = { onDrag(it, it.positionChange()) }
        )
        if (upEvent == null) {
            onDragCancel()
        } else {
            onDragEnd(upEvent)
        }
    }
}

private suspend inline fun AwaitPointerEventScope.drag(
    pointerId: PointerId,
    onDrag: (PointerInputChange) -> Unit
): PointerInputChange? {
    val isPointerUp = currentEvent.changes.fastFirstOrNull { it.id == pointerId }?.pressed != true
    if (isPointerUp) return null

    var pointer = pointerId
    while (true) {
        val change = awaitDragOrUp(pointer) ?: return null
        if (change.isConsumed) return null
        if (change.changedToUpIgnoreConsumed()) return change
        onDrag(change)
        pointer = change.id
    }
}

private suspend inline fun AwaitPointerEventScope.awaitDragOrUp(
    pointerId: PointerId
): PointerInputChange? {
    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent()
        val dragEvent = event.changes.fastFirstOrNull { it.id == pointer } ?: return null
        if (dragEvent.changedToUpIgnoreConsumed()) {
            val otherDown = event.changes.fastFirstOrNull { it.pressed }
            if (otherDown == null) {
                return dragEvent
            }
            pointer = otherDown.id
        } else if (dragEvent.previousPosition != dragEvent.position) {
            return dragEvent
        }
    }
}

/**
 * The docked navigation bar, ported from Gio470/Bus-tracker's AxManager (AxActivity.BottomBar).
 *
 * It folds the way the floating bar does, down to one bubble with the current destination in it,
 * and is built the same way for the same reason: the surface, the row of tabs on it and the
 * bubble's button are siblings in one slot, and the surface is the only one of them the fold
 * re-measures (see [dockedFoldedSurface] and [BarFold]).
 */
@Composable
private fun DockedGlassBottomBar(
    tabs: List<GlassBottomBarTab>,
    selectedIndex: () -> Int,
    onSelected: (Int) -> Unit,
    onSettings: () -> Unit,
    isOnSettings: () -> Boolean,
    colors: GlassBottomBarColors,
    backdrop: Backdrop?,
    isBlurEnabled: Boolean,
    effects: com.elitedarkkaiser.redmagic.ui.GlassPrefs.Effects,
    /** How far the bar has folded. Null keeps it out for good, as a preview of it would want. */
    collapse: BarCollapseState? = null,
    /** The folded bar's bubble was pressed. */
    onExpand: () -> Unit = {},
    /** False in the playground's preview, where there is no system bar underneath to clear. */
    applyNavigationInset: Boolean = true,
    /** A page is open over the tabs: nothing on the row is to be pressed (see [BarFold.away]). */
    away: Boolean = false,
    /**
     * How far the bar is a page's back row and not this one: 0 to 1 as a page opens. The surface
     * stays, coming down to that row's height, and the tabs go from it.
     */
    swap: () -> Float = { 0f }
) {
    val frosted = backdrop != null && isBlurEnabled
    val corner = effects.dockedCornerDp.dp
    // What of the bar is under its row of tabs: the bottom rounding, which is pushed off the
    // screen, and the gesture inset, so the row sits above the home indicator rather than under
    // it -- the floating bar takes the same inset as bottom padding.
    val sunk = if (applyNavigationInset) {
        corner + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    } else {
        0.dp
    }

    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val accent = colors.accent
    // The destination the bar folds down to. Settings is one of them here, the last in the row.
    // Animated, so a change of destination part way through a fold slides the bar over to the
    // new one instead of jumping to it.
    val anchor = animateFloatAsState(
        targetValue = if (isOnSettings()) tabs.size.toFloat() else selectedIndex().toFloat(),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dockedFoldAnchor"
    )
    val fold = remember(collapse, tabs.size, isLtr, accent, anchor, away) {
        BarFold(
            count = tabs.size + 1,
            isLtr = isLtr,
            accent = accent,
            progress = { collapse?.progress ?: 0f },
            anchor = { anchor.value },
            // The selected tab is already drawn in the accent here; there is nothing to add.
            marked = { 0f },
            docked = true,
            away = away
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            // Only on the real bar: the preview has no screen edge to hide the rounding behind,
            // and there the whole shape is the thing worth seeing.
            .graphicsLayer { translationY = if (applyNavigationInset) corner.toPx() else 0f }
    ) {
        // The surface. Nothing inside it: it is the one piece of the bar the fold re-measures, and
        // tabs inside it would be re-measured, and clipped to it, along with it.
        Box(
            Modifier
                .matchParentSize()
                .dockedFoldedSurface(fold, sunk, swap)
                .dockedBarSurface(fold, corner, colors, backdrop, frosted, effects)
        )

        CompositionLocalProvider(LocalBarFold provides fold) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        // Off toward the start as a page comes in from the end, and back the
                        // same way: the row moves the way the page over it does.
                        val gone = smoothstep(0f, SwapTabsGone, swap())
                        alpha = 1f - gone
                        translationX = -SwapSlide.toPx() * gone * if (isLtr) 1f else -1f
                    }
                    .padding(top = DockedRowPadding, bottom = DockedRowPadding + sunk),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val onSettingsTab = isOnSettings()
                tabs.forEachIndexed { index, tab ->
                    DockedGlassBottomBarItem(
                        glyph = tab.glyph,
                        label = tab.label,
                        // Nothing in the row is selected while Settings is open, which is what says
                        // Settings is a destination rather than an action taken from one of these.
                        selected = !onSettingsTab && selectedIndex() == index,
                        colors = colors,
                        onClick = { onSelected(index) },
                        index = index
                    )
                }
                DockedGlassBottomBarItem(
                    glyph = com.elitedarkkaiser.redmagic.ui.Icons.SETTINGS,
                    label = "Settings",
                    selected = onSettingsTab,
                    colors = colors,
                    onClick = onSettings,
                    index = tabs.size
                )
            }
        }

        if (collapse != null) {
            FoldedBarButton(
                fold = fold,
                description = "Tabs",
                actionLabel = "Show tabs",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = BarHorizontalPadding)
                    .offset(y = -(sunk + DockedBubbleLift))
            ) {
                collapse.settle(collapsed = false)
                onExpand()
            }
        }
    }
}

/**
 * One destination in the docked bar: the icon in a pill that fills in when selected, the label
 * under it.
 */
@Composable
private fun RowScope.DockedGlassBottomBarItem(
    glyph: String,
    label: String,
    selected: Boolean,
    colors: GlassBottomBarColors,
    onClick: () -> Unit,
    /** Where this destination is in the row, which is what places it in the bar's fold. */
    index: Int = 0
) {
    // Same reasoning as the floating bar: 0.7 was not far enough from the accent to read.
    val content by animateColorAsState(
        targetValue = if (selected) colors.accent else colors.onSurfaceVariant.copy(alpha = 0.45f),
        animationSpec = tween(durationMillis = 220),
        label = "dockedItemColor"
    )
    // The pill used to appear and vanish between frames, which is the one place this bar read as
    // a set of buttons rather than a bar. It grows out of the middle on a slightly bouncy spring
    // and takes the icon up with it, so the selection moves rather than teleports.
    val selection by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.62f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "dockedItemSelection"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "dockedItemPress"
    )
    val fold = LocalBarFold.current
    // Folded, a tab is not a button, for the reasons FloatingGlassBottomBarItem gives: the bubble
    // is, and a tab left pressable under and beside it takes presses that were not meant for it.
    val pressable = fold == null || !(fold.folded || fold.away)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .weight(1f)
            .then(
                if (fold != null) {
                    // Ahead of the click target in the chain, so a tab is pressed where it is
                    // drawn. Moving and fading are two layers here as they are on the floating bar.
                    Modifier
                        .graphicsLayer {
                            translationX = with(fold) { shift(index.toFloat(), size.width) }
                            // And down onto the line through the middle of the bubble, which is a
                            // little under where the icon sits in its tab. Worked out from the
                            // tab's own height, so it holds whatever size the label is set in.
                            val iconMiddle = DockedItemPadding.toPx() + DockedIconBoxHeight.toPx() / 2f
                            val bubbleMiddle = size.height + DockedRowPadding.toPx() -
                                DockedBubbleLift.toPx() - FabDiameter.toPx() / 2f
                            // On the bounce the bar rises, and what is on it rides half of that.
                            translationY = (bubbleMiddle - iconMiddle) * fold.settled -
                                with(fold) { rise() } / 2f
                        }
                        .graphicsLayer {
                            val gone = fold.gone(index, fold.fraction)
                            if (gone > 0f) {
                                alpha = 1f - gone
                                val shrunk = lerp(1f, FadingTabScale, gone)
                                scaleX = shrunk
                                scaleY = shrunk
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            }
                        }
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (pressable) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        // The pill below is the feedback; a ripple on top of it reads as two answers
                        // to one tap, and a ripple over glass is muddy anyway.
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    // Nothing to read out either: folded, the bubble's button speaks for the bar.
                    Modifier.clearAndSetSemantics {}
                }
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .padding(vertical = DockedItemPadding)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(width = 58.dp, height = DockedIconBoxHeight)
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        // Widens as it fades in, so the pill reads as opening around the icon.
                        scaleX = 0.6f + 0.4f * selection
                        // And gone early in the fold: the bubble holds the icon and nothing else.
                        alpha = selection * (1f - smoothstep(0f, PillFadeEnd, fold?.fraction ?: 0f))
                    }
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = 0.26f))
            )
            Text(
                text = glyph,
                color = content,
                fontSize = 17.sp,
                lineHeight = 17.sp,
                fontFamily = faSolid(),
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer {
                    // Lifted a little in its pill while selected. In the bubble there is no pill
                    // to be lifted in, and it sits on the middle.
                    translationY = -1.5.dp.toPx() * selection * (1f - (fold?.settled ?: 0f))
                    val scale = 1f + 0.08f * selection
                    scaleX = scale
                    scaleY = scale
                }
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = content,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = if (fold != null) {
                Modifier.graphicsLayer {
                    alpha = 1f - smoothstep(0f, LabelFadeEnd, fold.fraction)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
            } else {
                Modifier
            }
        )
    }
}
