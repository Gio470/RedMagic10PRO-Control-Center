/*
 * The docked drawer is adapted from Morphe Manager's DockedPanel and PanelHeader
 * (https://github.com/MorpheApp/morphe-manager, GPL-3.0, Copyright 2026 Morphe),
 * by way of Persona's ui/Panel.kt (GPL-3.0).
 */
package com.elitedarkkaiser.redmagic.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The drawers open over one activity. [CardDrawer] adds to it and [DrawerLayer] draws it at the top
 * of the glass scaffold, so a drawer covers the bars and can blur what is behind it.
 */
internal class DrawerStack {
    /** One open drawer: the [view] [CardDrawer] built and the [panel] that closes it. */
    class Entry(
        val view: View,
        val panel: Panel,
        /** Colours taken when it opened. */
        val surface: Int,
        val edge: Int,
        val motion: MotionPrefs.Preset,
    ) {
        internal val visible = MutableTransitionState(false)

        /** How far the finger has drawn it down, in px. */
        internal val dragOffset = mutableFloatStateOf(0f)
        internal var height = 0
        internal var scope: CoroutineScope? = null
        private var settling: Job? = null

        fun dragBy(delta: Float) {
            settling?.cancel()
            dragOffset.floatValue = (dragOffset.floatValue + delta).coerceIn(0f, height.toFloat())
        }

        /** Past half its height, or on a flick faster than [flick] px/s, it closes; otherwise it settles back. */
        fun release(velocity: Float, flick: Float) {
            if (dragOffset.floatValue > height / 2f || velocity > flick) {
                panel.cancel()
                return
            }
            val from = dragOffset.floatValue
            settling = scope?.launch { animate(from, 0f) { value, _ -> dragOffset.floatValue = value } }
            if (settling == null) dragOffset.floatValue = 0f
        }
    }

    internal val entries = mutableStateListOf<Entry>()

    fun show(entry: Entry) {
        entries += entry
        entry.visible.targetState = true
    }

    /** Starts the slide out; [DrawerLayer] drops the entry once it is gone. */
    fun hide(entry: Entry) {
        entry.visible.targetState = false
    }
}

private val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

private fun enter(motion: MotionPrefs.Preset): EnterTransition = when (motion) {
    MotionPrefs.Preset.OFF -> EnterTransition.None
    MotionPrefs.Preset.SOFT ->
        slideInVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) { it } + fadeIn(tween(180))
    MotionPrefs.Preset.Q_BOUNCY ->
        slideInVertically(spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) { it } + fadeIn(tween(180))
}

private fun exit(motion: MotionPrefs.Preset): ExitTransition =
    if (motion == MotionPrefs.Preset.OFF) ExitTransition.None
    else slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(180))

/** How far a back gesture previews the drawer closing. */
private val BackSlide = 96.dp

/**
 * Draws the open drawers over everything in [BoxScope], blurring [backdrop] behind them where there
 * is one. While it is composed, [CardDrawer] opens its drawers here rather than in a window of their own.
 */
@Composable
internal fun BoxScope.DrawerLayer(backdrop: Backdrop?) {
    val activity = LocalContext.current.activity() ?: return
    val stack = remember(activity) { DrawerStack() }
    DisposableEffect(activity, stack) {
        CardDrawer.attach(activity, stack)
        onDispose { CardDrawer.detach(activity, stack) }
    }

    val top = stack.entries.lastOrNull { it.visible.targetState }
    if (top != null) {
        // No dim, as in Morphe, but the screen behind does not take taps while a drawer is up.
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(top) {
                    detectTapGestures { if (top.panel.cancelable) top.panel.cancel() }
                },
        )
    }
    for (entry in stack.entries.toList()) {
        key(entry) {
            AnimatedVisibility(
                entry.visible,
                Modifier.align(Alignment.BottomCenter),
                enter = enter(entry.motion),
                exit = exit(entry.motion),
            ) {
                DockedPanel(entry, backdrop)
            }
            LaunchedEffect(entry) {
                snapshotFlow { entry.visible.isIdle && !entry.visible.currentState && !entry.visible.targetState }
                    .first { it }
                stack.entries.remove(entry)
            }
        }
    }
}

@Composable
private fun DockedPanel(entry: DrawerStack.Entry, backdrop: Backdrop?) {
    val cancelable = entry.panel.cancelable
    val open = entry.visible.targetState
    val backProgress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    SideEffect { entry.scope = scope }

    PredictiveBackHandler(enabled = open && cancelable) { events ->
        try {
            events.collect { backProgress.snapTo(it.progress) }
            entry.panel.cancel()
        } catch (e: CancellationException) {
            scope.launch { backProgress.animateTo(0f) }
            throw e
        }
    }
    // A drawer that cannot be backed out of still keeps back from reaching the screen under it.
    BackHandler(enabled = open && !cancelable) {}

    val surface = Color(entry.surface)
    val fill = if (backdrop != null) {
        Modifier.drawBackdrop(
            backdrop,
            shape = { SheetShape },
            effects = {
                vibrancy()
                blur(24.dp.toPx())
            },
            onDrawSurface = { drawRect(surface.copy(alpha = 0.55f)) },
        )
    } else {
        Modifier.clip(SheetShape).background(surface)
    }

    Box(
        Modifier
            .fillMaxWidth()
            .belowStatusBar()
            .onSizeChanged { entry.height = it.height }
            .graphicsLayer {
                translationY = entry.dragOffset.floatValue +
                    FastOutSlowInEasing.transform(backProgress.value) * BackSlide.toPx()
            }
            .then(fill)
            .sheetBorder(Color(entry.edge), SheetShape),
    ) {
        AndroidView(
            factory = {
                (entry.view.parent as? ViewGroup)?.removeView(entry.view)
                entry.view
            },
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
        )
    }
}

/** Keeps the drawer under the status bar, so a tall one scrolls its content instead of running under it. */
@Composable
private fun Modifier.belowStatusBar(): Modifier {
    val statusBar = WindowInsets.statusBars
    return layout { measurable, constraints ->
        val room = if (constraints.hasBoundedHeight) {
            val max = (constraints.maxHeight - statusBar.getTop(this)).coerceAtLeast(constraints.minHeight)
            constraints.copy(maxHeight = max)
        } else {
            constraints
        }
        val placeable = measurable.measure(room)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

/** A 1dp edge around [shape] except along its bottom, which sits on the edge of the screen. */
private fun Modifier.sheetBorder(color: Color, shape: Shape): Modifier = drawWithCache {
    val stroke = 1.dp.toPx()
    val path = Path().apply {
        val inset = Size(size.width - stroke, size.height - stroke)
        val outline = shape.createOutline(inset, layoutDirection, this@drawWithCache)
        addOutline(outline)
        translate(Offset(stroke / 2, stroke / 2))
    }
    onDrawWithContent {
        drawContent()
        clipRect(bottom = size.height - stroke) { drawPath(path, color, style = Stroke(stroke)) }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
