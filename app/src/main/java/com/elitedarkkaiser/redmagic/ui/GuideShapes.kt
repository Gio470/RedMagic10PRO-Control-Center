package com.elitedarkkaiser.redmagic.ui

import android.animation.ArgbEvaluator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.core.graphics.ColorUtils
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import java.util.IdentityHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Material 3 Expressive's own shapes, each fitted to a square one unit across and kept.
 *
 * These are the library's polygons and not the polar outlines [CardShape] draws icons with. Those
 * are close at the size of an icon; at the size the first-run guide draws them the difference
 * shows, and only the real ones can be morphed corner to corner.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal object ExpressiveShapes {
    val circle: RoundedPolygon by lazy { MaterialShapes.Circle.normalized() }
    val cookie4: RoundedPolygon by lazy { MaterialShapes.Cookie4Sided.normalized() }
    val cookie6: RoundedPolygon by lazy { MaterialShapes.Cookie6Sided.normalized() }
    val cookie9: RoundedPolygon by lazy { MaterialShapes.Cookie9Sided.normalized() }
    val cookie12: RoundedPolygon by lazy { MaterialShapes.Cookie12Sided.normalized() }
    val clover4: RoundedPolygon by lazy { MaterialShapes.Clover4Leaf.normalized() }
    val clover8: RoundedPolygon by lazy { MaterialShapes.Clover8Leaf.normalized() }
    val sunny: RoundedPolygon by lazy { MaterialShapes.Sunny.normalized() }
    val verySunny: RoundedPolygon by lazy { MaterialShapes.VerySunny.normalized() }
    val softBurst: RoundedPolygon by lazy { MaterialShapes.SoftBurst.normalized() }
    val flower: RoundedPolygon by lazy { MaterialShapes.Flower.normalized() }
    val puffy: RoundedPolygon by lazy { MaterialShapes.Puffy.normalized() }
    val pentagon: RoundedPolygon by lazy { MaterialShapes.Pentagon.normalized() }
    val gem: RoundedPolygon by lazy { MaterialShapes.Gem.normalized() }
    val pill: RoundedPolygon by lazy { MaterialShapes.Pill.normalized() }
    val slanted: RoundedPolygon by lazy { MaterialShapes.Slanted.normalized() }
    val arch: RoundedPolygon by lazy { MaterialShapes.Arch.normalized() }
    val ghostish: RoundedPolygon by lazy { MaterialShapes.Ghostish.normalized() }
    val softBoom: RoundedPolygon by lazy { MaterialShapes.SoftBoom.normalized() }

    private val inner = IdentityHashMap<RoundedPolygon, Float>()

    /**
     * How far out from its middle [shape] is solid whichever way it is turned, against half its
     * width: 1 for a circle, and less the deeper a shape is cut into. Words set on a shape have to
     * stay inside this. Measured from the outline itself, once for each shape, and so right
     * whatever the library's numbers for a shape happen to be.
     */
    fun inner(shape: RoundedPolygon): Float = inner.getOrPut(shape) { measureInner(shape) }

    private fun measureInner(shape: RoundedPolygon): Float = try {
        val path = Path()
        Morph(shape, shape).toPath(0f, path)
        // Up from one unit across to a thousand. The measuring works to a tolerance in its own
        // units, and at one unit across a whole curve is within it.
        path.transform(Matrix().apply { setScale(MEASURE, MEASURE) })
        val measure = PathMeasure(path, true)
        val length = measure.length
        val at = FloatArray(2)
        var least = Float.MAX_VALUE
        if (length > 0f) {
            for (step in 0 until SAMPLES) {
                if (measure.getPosTan(length * step / SAMPLES, at, null)) {
                    least = min(least, hypot(at[0] - MEASURE / 2f, at[1] - MEASURE / 2f))
                }
            }
        }
        if (least == Float.MAX_VALUE) UNMEASURED else (least / (MEASURE / 2f)).coerceIn(0.3f, 1f)
    } catch (e: Exception) {
        UNMEASURED
    }

    private const val MEASURE = 1000f
    private const val SAMPLES = 720

    /** For a shape that could not be measured: small enough to be safe for any of them. */
    private const val UNMEASURED = 0.55f
}

/**
 * A weight on a spring, stepped by hand. The guide's shapes are drawn on a canvas, each frame from
 * a handful of these, which is not something a view property animation can drive.
 */
internal class Spring(var value: Float) {
    var target = value
    var velocity = 0f

    fun snap(to: Float) {
        value = to
        target = to
        velocity = 0f
    }

    /**
     * Moves on by [dt] seconds. [ratio] is the damping ratio: 1 settles without passing the
     * target, and less than 1 passes it and comes back. True while it is still moving.
     */
    fun step(dt: Float, stiffness: Float, ratio: Float): Boolean {
        val damping = 2f * ratio * sqrt(stiffness)
        var left = dt
        // In slices short enough that a stiff spring cannot run away between two frames.
        while (left > 0f) {
            val h = min(left, SLICE)
            velocity += (stiffness * (target - value) - damping * velocity) * h
            value += velocity * h
            left -= h
        }
        if (abs(target - value) < REST && abs(velocity) < REST) {
            value = target
            velocity = 0f
            return false
        }
        return true
    }

    private companion object {
        const val SLICE = 1f / 240f
        const val REST = 0.0004f
    }
}

/** How the guide's shapes move under each of Settings' motion presets. */
internal object GuideMotion {
    /** Stiffness and damping ratio, or null where everything jumps to where it is going. */
    fun spatial(context: Context): Pair<Float, Float>? = when (MotionPrefs.effective(context)) {
        MotionPrefs.Preset.Q_BOUNCY -> 170f to 0.48f
        MotionPrefs.Preset.SOFT -> 190f to 0.86f
        MotionPrefs.Preset.OFF -> null
    }

    fun still(context: Context): Boolean = MotionPrefs.effective(context) == MotionPrefs.Preset.OFF
}

/**
 * The change from one shape into another, worked out once. Where the library cannot match the two
 * up, corner to corner, it is the second shape standing still, and failing that nothing at all:
 * the guide stands between the user and the app, and a shape is not worth stopping it for.
 */
private fun morphOf(from: RoundedPolygon, to: RoundedPolygon): Morph? =
    try {
        Morph(from, to)
    } catch (e: Exception) {
        try {
            Morph(to, to)
        } catch (e: Exception) {
            null
        }
    }

/**
 * A view that draws one of the guide's pictures. A picture that cannot be drawn is given up on,
 * with what stopped it kept for a report, and is not let take the app down with it. The guide is
 * the first thing a new install shows, and would be the first thing it showed every time after.
 */
internal abstract class GuideArt(context: Context) : View(context) {
    private var broken = false

    /** Set to stop a picture that moves by itself from asking for its next frame. */
    var held = false

    override fun postInvalidateOnAnimation() {
        if (!held) super.postInvalidateOnAnimation()
    }

    protected abstract fun render(canvas: Canvas)

    final override fun onDraw(canvas: Canvas) {
        if (broken) return
        val saved = canvas.save()
        try {
            render(canvas)
        } catch (e: Exception) {
            broken = true
            com.elitedarkkaiser.redmagic.CrashLog.note(context, e)
        } finally {
            canvas.restoreToCount(saved)
        }
    }
}

/**
 * A shape that can become another, and the outline of whatever it is at this moment.
 *
 * The outline is worked out afresh only while the shape is changing. One that has settled is kept,
 * and turning it, moving it or stretching it after that is a transform of what was kept.
 */
internal class MorphingShape(start: RoundedPolygon) {
    /** What it is, or is on its way to being. */
    var shape = start
        private set

    private var morph = morphOf(start, start)

    /** 0 is what it was and 1 what it is becoming. A spring, so it can be a little past either. */
    val progress = Spring(1f)

    private val unit = Path()
    private var unitAt = Float.NaN
    private var unitDrawn = false

    /**
     * Starts it becoming [next], from what it was last told to be. That is not always what it
     * looks like at the time: a shape caught half way between two is neither of them, and there is
     * nothing to morph it from.
     */
    fun become(next: RoundedPolygon, animate: Boolean) {
        if (!animate && next === shape && !progress.moving()) return
        morph = morphOf(shape, next)
        shape = next
        unitAt = Float.NaN
        if (animate) {
            progress.snap(0f)
            progress.target = 1f
        } else {
            progress.snap(1f)
        }
    }

    /**
     * Writes the outline into [path]: [wide] by [high] about a point, and turned by [degrees]
     * first, while it is still as wide as it is high. So a shape drawn wider than it is high keeps
     * its place as it turns, and what goes round is the pattern of its edge. One that cannot be
     * drawn comes out as an oval.
     */
    fun outline(
        path: Path, matrix: Matrix, cx: Float, cy: Float, wide: Float, high: Float, degrees: Float
    ) {
        val at = progress.value
        if (at != unitAt) {
            unitAt = at
            unit.rewind()
            val current = morph
            unitDrawn = current != null && try {
                current.toPath(at, unit)
                true
            } catch (e: Exception) {
                false
            }
        }
        path.rewind()
        if (!unitDrawn) {
            path.addOval(cx - wide / 2f, cy - high / 2f, cx + wide / 2f, cy + high / 2f, Path.Direction.CW)
            return
        }
        matrix.reset()
        // The shapes sit in a square from 0 to 1, so their middle is at a half.
        matrix.postTranslate(-0.5f, -0.5f)
        matrix.postRotate(degrees)
        matrix.postScale(wide, high)
        matrix.postTranslate(cx, cy)
        unit.transform(matrix, path)
    }
}

private fun Spring.moving(): Boolean = value != target || velocity != 0f

/** One of the backdrop's shapes on one page: where, how big, how strong, and what shape. */
internal class Spot(
    /** Its middle, as parts of the screen's width and height. */
    val x: Float,
    val y: Float,
    val sizeDp: Float,
    val alpha: Float,
    val shape: RoundedPolygon,
    /** What it turns into and back again while the page stays up. */
    val other: RoundedPolygon
)

/**
 * The guide's backdrop: one large shape behind the middle of the page and five smaller ones
 * scattered round it, in the theme's colours and mostly see-through.
 *
 * Every page has its own arrangement. Changing the page does not swap one set for another: each
 * shape travels to its new place and size and becomes its new shape on the way. Between page
 * changes none of them is still. They drift, turn, breathe, and every so often become another
 * shape and later the first one again.
 *
 * It stops drawing while it cannot be seen, and with motion off it draws the shapes once, where
 * they belong, and leaves them there.
 */
@SuppressLint("ViewConstructor")
internal class ShapeField(context: Context) : GuideArt(context) {

    private class Piece(
        val color: Int,
        val spots: List<Spot>,
        /** Seconds for one whole turn, backwards if negative, and for one drift round its place. */
        val turnSeconds: Float,
        val driftSeconds: Float,
        /** How long it rests as one shape before becoming the other. */
        val swapSeconds: Float,
        /** Sets it apart from the others, so no two move together. */
        val offset: Float
    ) {
        val x = Spring(spots[0].x)
        val y = Spring(spots[0].y)
        val size = Spring(spots[0].sizeDp)
        val strength = Spring(spots[0].alpha)
        val spin = Spring(0f)
        val grow = Spring(0f)
        val shape = MorphingShape(spots[0].shape)

        /** Seconds still to go before it starts to appear. */
        var wait = 0f
        var rested = offset
        var swapped = false
    }

    private val m3 = M3(context)
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val matrix = Matrix()
    private val started = SystemClock.uptimeMillis()
    private var lastFrame = 0L
    private var page = 0

    private val pieces: List<Piece> = run {
        val s = ExpressiveShapes
        listOf(
            // The large one. It is behind the words, so it is the faintest where there are most.
            Piece(m3.secondaryContainer, listOf(
                Spot(0.50f, 0.57f, 280f, 0.36f, s.sunny, s.cookie9),
                Spot(0.78f, 0.52f, 300f, 0.22f, s.flower, s.cookie9),
                Spot(0.24f, 0.62f, 290f, 0.26f, s.cookie12, s.clover8),
                Spot(0.50f, 0.52f, 310f, 0.36f, s.flower, s.sunny)
            ), 140f, 31f, 13f, 0.0f),
            // Upper left.
            Piece(m3.tertiary, listOf(
                Spot(0.09f, 0.31f, 88f, 0.24f, s.puffy, s.cookie4),
                Spot(0.15f, 0.25f, 64f, 0.18f, s.gem, s.pentagon),
                Spot(0.06f, 0.37f, 104f, 0.20f, s.clover4, s.cookie6),
                Spot(0.12f, 0.29f, 78f, 0.24f, s.softBoom, s.puffy)
            ), -70f, 19f, 9f, 1.3f),
            // Upper right.
            Piece(m3.primary, listOf(
                Spot(0.91f, 0.36f, 66f, 0.20f, s.gem, s.slanted),
                Spot(0.89f, 0.21f, 92f, 0.16f, s.clover4, s.sunny),
                Spot(0.94f, 0.31f, 70f, 0.18f, s.pentagon, s.gem),
                Spot(0.88f, 0.39f, 100f, 0.20f, s.cookie6, s.clover4)
            ), 55f, 17f, 11f, 2.6f),
            // Lower left.
            Piece(m3.secondaryContainer, listOf(
                Spot(0.05f, 0.76f, 116f, 0.60f, s.clover4, s.cookie6),
                Spot(0.02f, 0.64f, 84f, 0.42f, s.arch, s.pill),
                Spot(0.08f, 0.88f, 96f, 0.50f, s.sunny, s.verySunny),
                Spot(0.04f, 0.72f, 124f, 0.60f, s.cookie4, s.ghostish)
            ), -90f, 23f, 12f, 3.9f),
            // Lower right.
            Piece(m3.tertiaryContainer, listOf(
                Spot(0.95f, 0.80f, 98f, 0.60f, s.cookie6, s.softBurst),
                Spot(0.96f, 0.86f, 128f, 0.45f, s.cookie4, s.clover4),
                Spot(0.93f, 0.72f, 84f, 0.50f, s.ghostish, s.arch),
                Spot(0.96f, 0.82f, 92f, 0.60f, s.verySunny, s.sunny)
            ), 80f, 27f, 10f, 5.2f),
            // Along the bottom, behind the buttons.
            Piece(m3.primary, listOf(
                Spot(0.42f, 0.92f, 72f, 0.16f, s.pill, s.slanted),
                Spot(0.30f, 0.95f, 60f, 0.12f, s.softBoom, s.cookie9),
                Spot(0.57f, 0.94f, 76f, 0.14f, s.slanted, s.pill),
                Spot(0.36f, 0.91f, 66f, 0.16f, s.pentagon, s.gem)
            ), -60f, 15f, 8f, 0.7f)
        )
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val still = GuideMotion.still(context)
        pieces.forEachIndexed { order, piece ->
            // From nothing, one after another, the first time they are seen.
            if (still) {
                piece.grow.snap(1f)
            } else {
                piece.grow.target = 1f
                piece.wait = ARRIVE_AFTER + order * ARRIVE_APART
            }
        }
    }

    /** Sends every shape to where it belongs on page [index], as what it is there. */
    fun setPage(index: Int, animate: Boolean) {
        page = index
        val moving = animate && !GuideMotion.still(context)
        pieces.forEachIndexed { order, piece ->
            val spot = piece.spots[index.coerceIn(0, piece.spots.size - 1)]
            if (moving) {
                piece.x.target = spot.x
                piece.y.target = spot.y
                piece.size.target = spot.sizeDp
                piece.strength.target = spot.alpha
                // A part turn on the way, each its own amount and every other one backwards.
                piece.spin.target += (if (order % 2 == 0) 1f else -1f) * (48f + 13f * order)
            } else {
                piece.x.snap(spot.x)
                piece.y.snap(spot.y)
                piece.size.snap(spot.sizeDp)
                piece.strength.snap(spot.alpha)
            }
            piece.shape.become(spot.shape, moving)
            piece.rested = 0f
            piece.swapped = false
        }
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            // Not from where it left off: the time away would be taken in one stride.
            lastFrame = 0L
            invalidate()
        }
    }

    override fun render(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val base = GuideMotion.spatial(context)
        val still = base == null
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else min((now - lastFrame) / 1000f, 0.05f)
        lastFrame = now
        val seconds = if (still) 0f else (now - started) / 1000f
        // Softer than the badge's: these are big, and a big thing that bounces is a distraction.
        val stiffness = (base?.first ?: 1f) * 0.34f
        val ratio = max(base?.second ?: 1f, 0.74f)
        val pop = base?.second ?: 1f

        for (piece in pieces) {
            if (still) {
                // Motion switched off part way there: where it was going is where it is.
                piece.x.snap(piece.x.target)
                piece.y.snap(piece.y.target)
                piece.size.snap(piece.size.target)
                piece.strength.snap(piece.strength.target)
                piece.spin.snap(piece.spin.target)
                piece.grow.snap(1f)
                piece.shape.progress.snap(1f)
            } else {
                if (piece.wait > 0f) piece.wait -= dt else piece.grow.step(dt, stiffness * 2.2f, pop)
                piece.x.step(dt, stiffness, ratio)
                piece.y.step(dt, stiffness, ratio)
                piece.size.step(dt, stiffness, ratio)
                piece.strength.step(dt, stiffness, 1f)
                piece.spin.step(dt, stiffness * 0.8f, 1f)
                val changing = piece.shape.progress.step(dt, stiffness * 1.2f, ratio)
                // Having been one shape for long enough, it becomes its other one, and later back.
                piece.rested = if (changing) 0f else piece.rested + dt
                if (piece.rested > piece.swapSeconds) {
                    piece.rested = 0f
                    piece.swapped = !piece.swapped
                    val spot = piece.spots[page.coerceIn(0, piece.spots.size - 1)]
                    piece.shape.become(if (piece.swapped) spot.other else spot.shape, animate = true)
                    piece.spin.target += if (piece.turnSeconds > 0f) 45f else -45f
                }
            }

            val around = 2f * PI.toFloat() * seconds / piece.driftSeconds + piece.offset
            val breath = if (still) 1f else 1f + 0.03f * sin(around * 2.5f)
            val size = piece.size.value * density * piece.grow.value * breath
            if (size <= 0.5f) continue
            val wander = if (still) 0f else size * 0.07f
            val cx = w * piece.x.value + cos(around) * wander
            val cy = h * piece.y.value + sin(around * 1.3f) * wander
            val degrees = piece.offset * 40f + 360f * seconds / piece.turnSeconds + piece.spin.value
            piece.shape.outline(path, matrix, cx, cy, size, size, degrees)
            paint.color = ColorUtils.setAlphaComponent(
                piece.color, (255 * piece.strength.value.coerceIn(0f, 1f)).toInt()
            )
            canvas.drawPath(path, paint)
        }
        if (!still) postInvalidateOnAnimation()
    }

    private companion object {
        /** When the first shape starts to appear, and how long after it each of the rest does. */
        const val ARRIVE_AFTER = 0.10f
        const val ARRIVE_APART = 0.07f
    }
}

/** What the guide's badge shows for one page. */
internal class BadgeScene(
    val shape: RoundedPolygon,
    var title: String,
    /** A smaller line under the title, or none. */
    var subtitle: String?,
    val fill: Int,
    val ink: Int,
    /** How wide it is against how high. */
    val aspect: Float,
    /** How much of the room it is given it takes, where 1 is as big as it gets. */
    val scale: Float
)

/**
 * The title of each page of the guide, written on a Material shape drawn wide.
 *
 * The shape is turned before it is stretched, so the plate stays where it is and what moves is its
 * edge: the scallops or the points travel slowly round the rim. A paler copy behind it goes round
 * the other way, and shows between them.
 *
 * Changing the page does not swap it for another. The same plate becomes the next shape, corner by
 * corner, on a spring that carries it a little too far and back, with a kick of spin, while its
 * colour, its size and its words change over. The words are sized to stay inside the part of the
 * shape that is solid whichever way it is turned.
 *
 * A tap gives it a push, for no reason but that it is the kind of thing that asks to be pushed.
 */
@SuppressLint("ViewConstructor")
internal class TitleBadge(context: Context, private val scenes: List<BadgeScene>) : GuideArt(context) {

    /** A scene's words, set to fit the plate at the size the view is now. */
    private class Words(
        val title: StaticLayout,
        val subtitle: StaticLayout?,
        val titlePaint: TextPaint,
        val subtitlePaint: TextPaint?,
        /** The width the lines were centred in, and the height of the lot. */
        val wide: Int,
        val high: Float,
        val gap: Float
    )

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val matrix = Matrix()
    private val evaluator = ArgbEvaluator()
    private val heavy = Typeface.create(Typeface.SANS_SERIF, 800, false)
    private val medium = Typeface.create(Typeface.SANS_SERIF, 500, false)
    private val started = SystemClock.uptimeMillis()
    private var lastFrame = 0L

    private var from = scenes[0]
    private var to = scenes[0]
    private val plate = MorphingShape(to.shape)

    /** The paler copy behind. Softer on its spring, and so a little behind in time as well. */
    private val echo = MorphingShape(to.shape)

    /** Degrees of turn added by page changes and taps, on top of the steady turning. */
    private val spin = Spring(0f)

    /** Its size: from three quarters when it first appears, dipped by a page change or a press. */
    private val grow = Spring(ARRIVE_FROM).apply { target = 1f }

    private val words = arrayOfNulls<Words>(scenes.size)

    init {
        isAccessibilityHeading = true
        describe(to)
        if (GuideMotion.still(context)) grow.snap(1f)
    }

    /** Becomes page [index]'s plate. */
    fun setScene(index: Int, animate: Boolean) {
        val next = scenes[index.coerceIn(0, scenes.size - 1)]
        describe(next)
        if (next === to) {
            invalidate()
            return
        }
        from = to
        to = next
        val moving = animate && !GuideMotion.still(context)
        plate.become(next.shape, moving)
        echo.become(next.shape, moving)
        if (moving) {
            spin.target += SPIN_KICK
            // Down a little, for the spring to bring back up as the new shape arrives.
            grow.value = min(grow.value, PAGE_DIP)
        }
        invalidate()
    }

    /** Changes what scene [index] says, for a title not known until its page is reached. */
    fun retitle(index: Int, title: String, subtitle: String?) {
        val scene = scenes.getOrNull(index) ?: return
        if (scene.title == title && scene.subtitle == subtitle) return
        scene.title = title
        scene.subtitle = subtitle
        words[index] = null
        if (scene === to) describe(scene)
        invalidate()
    }

    private fun describe(scene: BadgeScene) {
        contentDescription = scene.subtitle?.let { "${scene.title}, $it" } ?: scene.title
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Set for a plate of another size.
        words.fill(null)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (GuideMotion.still(context)) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                grow.target = PRESSED
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                grow.target = 1f
                spin.target += TAP_KICK
                UiHaptics.perform(this, UiHaptics.Kind.TICK)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                grow.target = 1f
                invalidate()
            }
        }
        return true
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            lastFrame = 0L
            invalidate()
        }
    }

    /** How wide [scene]'s plate is at rest in a view [w] by [h]. Its height is that over its aspect. */
    private fun wide(scene: BadgeScene, w: Float, h: Float): Float =
        min(h * FIT, w * FIT / scene.aspect) * scene.scale * scene.aspect

    override fun render(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val spring = GuideMotion.spatial(context)
        val still = spring == null
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else min((now - lastFrame) / 1000f, 0.05f)
        lastFrame = now
        val seconds = if (still) 0f else (now - started) / 1000f

        if (spring != null) {
            plate.progress.step(dt, spring.first, spring.second)
            echo.progress.step(dt, spring.first * 0.6f, spring.second)
            spin.step(dt, spring.first * 0.5f, min(1f, spring.second + 0.3f))
            grow.step(dt, spring.first * 1.4f, spring.second)
        } else {
            // Motion switched off part way there: everything is where it was going.
            plate.progress.snap(1f)
            echo.progress.snap(1f)
            spin.snap(spin.target)
            grow.snap(1f)
        }

        val t = plate.progress.value
        val shown = t.coerceIn(0f, 1f)
        val cx = w / 2f
        val cy = h / 2f
        val breath = if (still) 1f else 1f + BREATH * sin(2f * PI.toFloat() * seconds / BREATH_SECONDS)
        val size = grow.value * breath
        val fromWide = wide(from, w, h)
        val toWide = wide(to, w, h)
        val fromHigh = fromWide / from.aspect
        val toHigh = toWide / to.aspect
        val plateWide = (fromWide + (toWide - fromWide) * t) * size
        val plateHigh = (fromHigh + (toHigh - fromHigh) * t) * size
        if (plateWide <= 0f || plateHigh <= 0f) {
            if (!still) postInvalidateOnAnimation()
            return
        }
        val turning = 360f * seconds / TURN_SECONDS + spin.value
        val tone = evaluator.evaluate(shown, from.fill, to.fill) as Int

        echo.outline(path, matrix, cx, cy, plateWide * ECHO_SIZE, plateHigh * ECHO_SIZE, -turning * 0.7f)
        fill.color = ColorUtils.setAlphaComponent(tone, ECHO_ALPHA)
        canvas.drawPath(path, fill)

        plate.outline(path, matrix, cx, cy, plateWide, plateHigh, turning)
        fill.color = ColorUtils.setAlphaComponent(tone, PLATE_ALPHA)
        canvas.drawPath(path, fill)

        if (from === to) {
            drawWords(canvas, to, w, h, cx, cy, 1f, size)
        } else {
            // The old words go early and the new ones come late, so the two are never read at once.
            val leaving = 1f - shown / WORDS_OUT
            if (leaving > 0f) drawWords(canvas, from, w, h, cx, cy, leaving, size * (0.9f + 0.1f * leaving))
            val arriving = ((shown - WORDS_IN) / WORDS_SPAN).coerceIn(0f, 1f)
            if (arriving > 0f) {
                drawWords(canvas, to, w, h, cx, cy, arriving, size * (0.84f + 0.16f * t.coerceIn(0f, 1.25f)))
            }
        }
        if (!still) postInvalidateOnAnimation()
    }

    private fun drawWords(
        canvas: Canvas, scene: BadgeScene, w: Float, h: Float,
        cx: Float, cy: Float, alpha: Float, scale: Float
    ) {
        val index = scenes.indexOf(scene)
        if (index < 0) return
        val set = words[index] ?: layOut(scene, w, h)?.also { words[index] = it } ?: return
        val strength = (255 * alpha.coerceIn(0f, 1f)).toInt()
        if (strength <= 0) return
        set.titlePaint.alpha = strength
        set.subtitlePaint?.alpha = (strength * SUBTITLE_ALPHA).toInt()
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        canvas.translate(-set.wide / 2f, -set.high / 2f)
        set.title.draw(canvas)
        set.subtitle?.let {
            canvas.translate(0f, set.title.height + set.gap)
            it.draw(canvas)
        }
        canvas.restore()
    }

    /**
     * Sets [scene]'s words for its plate at rest, as large as they go and still stay inside the
     * oval that is solid however the plate is turned. Null if that could not be done, which leaves
     * a plate with nothing written on it and the page under it saying what it is.
     */
    private fun layOut(scene: BadgeScene, w: Float, h: Float): Words? = try {
        val plateWide = wide(scene, w, h)
        val solid = ExpressiveShapes.inner(scene.shape) * WORDS_FIT
        // Half the width and half the height of that oval.
        val a = plateWide / 2f * solid
        val b = plateWide / scene.aspect / 2f * solid
        if (a < 1f || b < 1f) {
            null
        } else {
            val metrics = resources.displayMetrics
            var titleSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TITLE_SP, metrics)
            var subtitleSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, SUBTITLE_SP, metrics)
            val room = max(1, (2f * a).toInt())
            var set: Words? = null
            for (attempt in 0 until SHRINKS) {
                val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = heavy
                    textSize = titleSize
                    color = scene.ink
                }
                val title = block(scene.title, titlePaint, room)
                val line = scene.subtitle
                val subtitlePaint = if (line == null) null else TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = medium
                    textSize = subtitleSize
                    color = scene.ink
                }
                val subtitle = if (line == null || subtitlePaint == null) null else block(line, subtitlePaint, room)
                val gap = if (subtitle == null) 0f else SUBTITLE_GAP_DP * density
                val high = title.height + gap + (subtitle?.height ?: 0)
                val across = max(widest(title), subtitle?.let { widest(it) } ?: 0f)
                set = Words(title, subtitle, titlePaint, subtitlePaint, room, high, gap)
                val x = across / 2f / a
                val y = high / 2f / b
                if (x * x + y * y <= 1f) break
                titleSize *= 0.9f
                subtitleSize *= 0.93f
            }
            set
        }
    } catch (e: Exception) {
        null
    }

    private fun block(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

    private fun widest(layout: StaticLayout): Float {
        var most = 0f
        for (line in 0 until layout.lineCount) most = max(most, layout.getLineWidth(line))
        return most
    }

    private companion object {
        /** One steady turn of the rim. Slow enough to be noticed only as not being still. */
        const val TURN_SECONDS = 64f
        const val BREATH = 0.012f
        const val BREATH_SECONDS = 4.6f

        /** The copy behind, against the plate, and how strongly each is drawn. */
        const val ECHO_SIZE = 1.1f
        const val ECHO_ALPHA = 102
        const val PLATE_ALPHA = 242

        /**
         * How much of the view the plate takes at rest. The copy behind is larger and has to fit
         * as well, with a little left over for the spring to carry both past their size.
         */
        const val FIT = 0.83f

        /** How much of the solid part of a shape the words may take. */
        const val WORDS_FIT = 0.94f
        const val TITLE_SP = 30f
        const val SUBTITLE_SP = 15f
        const val SUBTITLE_GAP_DP = 2f
        const val SUBTITLE_ALPHA = 0.86f

        /** How many times the words are made smaller to fit before they are left as they are. */
        const val SHRINKS = 9

        /** The old words are gone by this far through a change, and the new ones come in after. */
        const val WORDS_OUT = 0.4f
        const val WORDS_IN = 0.45f
        const val WORDS_SPAN = 0.35f

        const val ARRIVE_FROM = 0.75f
        const val PAGE_DIP = 0.86f
        const val PRESSED = 0.93f
        const val SPIN_KICK = 100f
        const val TAP_KICK = 60f
    }
}

/**
 * The welcome page's picture: the app's mark on a shape, and round it, on a path seen from a
 * little above, the four things the app is for, each an icon on a shape of its own.
 *
 * The four fly out from the middle when the page arrives and then keep going round. The ones on
 * the far side pass behind the middle and are drawn a little smaller, and the ones on the near
 * side pass in front. A tap sends them on a part of a turn.
 */
@SuppressLint("ViewConstructor")
internal class FeatureOrbit(context: Context, private val mark: Drawable?) : GuideArt(context) {

    private class Moon(
        val glyph: String,
        shape: RoundedPolygon,
        val fill: Int,
        val ink: Int,
        /** Seconds for one turn of its own shape, backwards if negative. Its icon stays upright. */
        val turnSeconds: Float
    ) {
        val outline = MorphingShape(shape)

        /** How far out along its path it is: 0 in the middle, 1 on the path. */
        val reach = Spring(0f)
        var wait = 0f
    }

    private val m3 = M3(context)
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Icons.typeface(context)
        textAlign = Paint.Align.CENTER
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val matrix = Matrix()
    private val started = SystemClock.uptimeMillis()
    private var lastFrame = 0L

    private val core = MorphingShape(ExpressiveShapes.flower)
    private val halo = MorphingShape(ExpressiveShapes.sunny)
    private val coreFill = m3.primary
    private val coreInk = m3.onPrimary
    private val haloFill = m3.primaryContainer
    private val dotColor = m3.outline

    /** The middle's size, from nothing when it first appears and squeezed by a press. */
    private val grow = Spring(0f)

    /** Degrees the four have been sent on by taps, on top of their steady going round. */
    private val push = Spring(0f)

    private val moons: List<Moon> = run {
        val s = ExpressiveShapes
        listOf(
            Moon(Icons.FAN, s.cookie6, m3.secondaryContainer, m3.onSecondaryContainer, 26f),
            Moon(Icons.LED, s.sunny, m3.tertiaryContainer, m3.onTertiaryContainer, -32f),
            Moon(Icons.TRIGGERS, s.clover4, m3.secondaryContainer, m3.onSecondaryContainer, 30f),
            Moon(Icons.PERF, s.cookie4, m3.tertiaryContainer, m3.onTertiaryContainer, -24f)
        )
    }

    init {
        contentDescription = "Cooling, lighting, triggers and performance"
        if (GuideMotion.still(context)) {
            grow.snap(1f)
            for (moon in moons) moon.reach.snap(1f)
        } else {
            grow.target = 1f
            moons.forEachIndexed { order, moon ->
                moon.reach.target = 1f
                moon.wait = FLY_AFTER + order * FLY_APART
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize((WANTED_DP * density).toInt(), heightMeasureSpec)
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (GuideMotion.still(context)) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                grow.target = PRESSED
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                grow.target = 1f
                push.target += TAP_KICK
                UiHaptics.perform(this, UiHaptics.Kind.TICK)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                grow.target = 1f
                invalidate()
            }
        }
        return true
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            lastFrame = 0L
            invalidate()
        }
    }

    override fun render(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val spring = GuideMotion.spatial(context)
        val still = spring == null
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else min((now - lastFrame) / 1000f, 0.05f)
        lastFrame = now
        val seconds = if (still) 0f else (now - started) / 1000f

        if (spring != null) {
            grow.step(dt, spring.first * 1.3f, spring.second)
            push.step(dt, spring.first * 0.3f, 1f)
            for (moon in moons) {
                if (moon.wait > 0f) moon.wait -= dt else moon.reach.step(dt, spring.first * 0.55f, spring.second)
            }
        } else {
            grow.snap(1f)
            push.snap(push.target)
            for (moon in moons) moon.reach.snap(1f)
        }

        val cx = w / 2f
        val cy = h / 2f
        val coreSize = min(h * 0.50f, w * 0.38f)
        val moonSize = coreSize * MOON_SIZE
        // The path is a circle seen from above it: as wide as there is room for, and flatter.
        // Never so flat that it runs under the paler shape, which it is drawn round.
        val rx = min(w / 2f - moonSize * 0.62f, coreSize * 1.22f)
        val ry = min(h / 2f - moonSize * 0.62f, rx * 0.66f)
        if (coreSize <= 0f || rx <= 0f || ry <= 0f) return
        val sweep = 360f * seconds / ORBIT_SECONDS + push.value

        // The path itself, as dots that creep round it the other way.
        var out = 0f
        for (moon in moons) out = max(out, moon.reach.value)
        out = out.coerceIn(0f, 1f)
        if (out > 0f) {
            dot.color = ColorUtils.setAlphaComponent(dotColor, (DOT_ALPHA * out).toInt())
            val creep = -360f * seconds / DOT_SECONDS
            for (step in 0 until DOTS) {
                val angle = Math.toRadians((creep + 360.0 * step / DOTS)).toFloat()
                canvas.drawCircle(
                    cx + rx * out * cos(angle), cy + ry * out * sin(angle), DOT_DP * density, dot
                )
            }
        }

        // The far side first, then the middle, then the near side over it.
        moons.forEachIndexed { order, moon ->
            val angle = Math.toRadians((sweep + 360.0 * order / moons.size)).toFloat()
            if (sin(angle) < 0f) drawMoon(canvas, moon, angle, cx, cy, rx, ry, moonSize, seconds)
        }

        val size = coreSize * grow.value * (if (still) 1f else 1f + 0.02f * sin(2f * PI.toFloat() * seconds / 4.2f))
        if (size > 0.5f) {
            val turning = 360f * seconds / CORE_SECONDS + push.value * 0.5f
            halo.outline(path, matrix, cx, cy, size * HALO_SIZE, size * HALO_SIZE, -turning * 0.6f)
            fill.color = haloFill
            canvas.drawPath(path, fill)
            core.outline(path, matrix, cx, cy, size, size, turning)
            fill.color = coreFill
            canvas.drawPath(path, fill)
            drawMark(canvas, cx, cy, size)
        }

        moons.forEachIndexed { order, moon ->
            val angle = Math.toRadians((sweep + 360.0 * order / moons.size)).toFloat()
            if (sin(angle) >= 0f) drawMoon(canvas, moon, angle, cx, cy, rx, ry, moonSize, seconds)
        }
        if (!still) postInvalidateOnAnimation()
    }

    private fun drawMoon(
        canvas: Canvas, moon: Moon, angle: Float,
        cx: Float, cy: Float, rx: Float, ry: Float, moonSize: Float, seconds: Float
    ) {
        val reach = moon.reach.value
        if (reach <= 0.01f) return
        // Nearer is lower on the path, and larger.
        val near = sin(angle) * 0.5f + 0.5f
        val size = moonSize * (FAR_SIZE + (1f - FAR_SIZE) * near) * (0.25f + 0.75f * reach.coerceIn(0f, 1.2f))
        val x = cx + rx * cos(angle) * reach
        val y = cy + ry * sin(angle) * reach
        moon.outline.outline(path, matrix, x, y, size, size, 360f * seconds / moon.turnSeconds)
        fill.color = moon.fill
        canvas.drawPath(path, fill)
        ink.color = moon.ink
        ink.textSize = size * GLYPH_SIZE
        val metrics = ink.fontMetrics
        canvas.drawText(moon.glyph, x, y - (metrics.ascent + metrics.descent) / 2f, ink)
    }

    private fun drawMark(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        if (mark != null) {
            // An adaptive icon's layer, of which the drawing is about the middle half. So the
            // layer is set as large as the shape, for the drawing to come out the size of an icon.
            val half = (size * MARK_SIZE / 2f).toInt()
            mark.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
            mark.setTint(coreInk)
            mark.draw(canvas)
            return
        }
        ink.color = coreInk
        ink.textSize = size * GLYPH_SIZE
        val metrics = ink.fontMetrics
        canvas.drawText(Icons.LOGO, cx, cy - (metrics.ascent + metrics.descent) / 2f, ink)
    }

    private companion object {
        /** How high it asks to be where it is not simply given what is left over. */
        const val WANTED_DP = 230f

        /** One time round for the four, one turn of the middle, and one creep round of the dots. */
        const val ORBIT_SECONDS = 38f
        const val CORE_SECONDS = 52f
        const val DOT_SECONDS = 90f

        /** The four against the middle, the far ones against the near ones, and the paler shape. */
        const val MOON_SIZE = 0.42f
        const val FAR_SIZE = 0.82f
        const val HALO_SIZE = 1.28f
        const val GLYPH_SIZE = 0.40f
        const val MARK_SIZE = 0.98f

        const val DOTS = 40
        const val DOT_DP = 1.5f
        const val DOT_ALPHA = 150f

        /** When the first of the four leaves the middle, and how long after it each of the rest. */
        const val FLY_AFTER = 0.30f
        const val FLY_APART = 0.11f

        const val PRESSED = 0.92f
        const val TAP_KICK = 70f
    }
}

/**
 * Whether a card's thing has been given or chosen: a ring until it has, and then the ring filled
 * in as a scalloped seal with a check on it, which arrives turning on the guide's spring.
 */
@SuppressLint("ViewConstructor")
internal class TickCircle(context: Context) : GuideArt(context) {
    private val m3 = M3(context)
    private val density = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = RING_DP * density
    }
    private val ringColor = m3.outline
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m3.primary }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Icons.typeface(context)
        textAlign = Paint.Align.CENTER
    }
    private val inkColor = m3.onPrimary
    private val seal = MorphingShape(ExpressiveShapes.cookie12)
    private val path = Path()
    private val matrix = Matrix()
    private val on = Spring(0f)
    private var lastFrame = 0L

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setOn(value: Boolean, animate: Boolean) {
        val to = if (value) 1f else 0f
        if (animate && !GuideMotion.still(context)) on.target = to else on.snap(to)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (SIZE_DP * density).toInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    override fun render(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else min((now - lastFrame) / 1000f, 0.05f)
        lastFrame = now
        val spring = GuideMotion.spatial(context)
        if (spring == null) on.snap(on.target)
        val moving = spring != null && on.step(dt, spring.first * 1.5f, spring.second)

        val cx = width / 2f
        val cy = height / 2f
        val size = min(width, height).toFloat()
        val t = on.value
        val shown = t.coerceIn(0f, 1f)
        if (shown < 1f) {
            ring.color = ColorUtils.setAlphaComponent(ringColor, (255 * (1f - shown)).toInt())
            canvas.drawCircle(cx, cy, size * RING_SIZE / 2f - ring.strokeWidth / 2f, ring)
        }
        if (t > 0.01f) {
            // Less than the whole view at rest, for the spring to have room to carry it past.
            val across = size * SEAL_SIZE * t
            seal.outline(path, matrix, cx, cy, across, across, (1f - t) * -120f)
            canvas.drawPath(path, fill)
            ink.color = ColorUtils.setAlphaComponent(inkColor, (255 * shown).toInt())
            ink.textSize = across * 0.46f
            val metrics = ink.fontMetrics
            canvas.drawText(Icons.CHECK, cx, cy - (metrics.ascent + metrics.descent) / 2f, ink)
        }
        if (moving) postInvalidateOnAnimation() else lastFrame = 0L
    }

    private companion object {
        const val SIZE_DP = 28f
        const val RING_DP = 2f
        const val RING_SIZE = 0.78f
        const val SEAL_SIZE = 0.86f
    }
}

/**
 * Where the guide has got to: a dot for each page, the current one drawn out into a bar. The bar
 * is not swapped from one dot to the next; it travels, on the same spring as everything else.
 */
@SuppressLint("ViewConstructor")
internal class PageDots(context: Context, private val pages: Int) : GuideArt(context) {
    private val m3 = M3(context)
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val evaluator = ArgbEvaluator()
    private val at = Spring(0f)
    private var lastFrame = 0L

    fun setPage(index: Int, animate: Boolean) {
        val to = index.coerceIn(0, pages - 1).toFloat()
        if (animate && !GuideMotion.still(context)) at.target = to else at.snap(to)
        contentDescription = "Step ${index + 1} of $pages"
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wide = (DOT + GAP) * (pages - 1) + BAR
        setMeasuredDimension(
            resolveSize((wide * density).toInt() + 1, widthMeasureSpec),
            resolveSize((DOT * density).toInt() + 1, heightMeasureSpec)
        )
    }

    override fun render(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else min((now - lastFrame) / 1000f, 0.05f)
        lastFrame = now
        val spring = GuideMotion.spatial(context)
        if (spring == null) at.snap(at.target)
        val moving = spring != null && at.step(dt, spring.first * 1.4f, max(spring.second, 0.62f))

        val dot = DOT * density
        val gap = GAP * density
        val extra = (BAR - DOT) * density
        val top = (height - dot) / 2f
        var left = 0f
        for (index in 0 until pages) {
            // 1 on the page it is at, falling to 0 a whole page away on either side.
            val near = (1f - abs(at.value - index)).coerceIn(0f, 1f)
            val wide = dot + extra * near
            rect.set(left, top, left + wide, top + dot)
            paint.color = evaluator.evaluate(near, m3.outlineVariant, m3.primary) as Int
            canvas.drawRoundRect(rect, dot / 2f, dot / 2f, paint)
            left += wide + gap
        }
        if (moving) postInvalidateOnAnimation() else lastFrame = 0L
    }

    private companion object {
        const val DOT = 8f
        const val GAP = 6f
        const val BAR = 26f
    }
}
