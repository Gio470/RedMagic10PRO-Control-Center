package com.elitedarkkaiser.redmagic.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.elitedarkkaiser.redmagic.BuildConfig
import com.elitedarkkaiser.redmagic.R
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The app's icon as a solid thing: a thick plate with the artwork standing off it in layers, seen
 * in perspective. It leans toward a finger, springs back when let go, and sways a little when
 * left alone. A tap makes the layers jump apart.
 *
 * The artwork ships as one mask per colour (see drawable-v31/ic_launcher_fg.xml), which is what
 * lets each colour stand at its own height. Nothing here is a 3D engine. Every layer is its flat
 * mask drawn several times on planes a little apart, the lower copies in a darker shade for its
 * sides, and each plane is placed by working out where its four corners land.
 */
@SuppressLint("ViewConstructor")
internal class TiltIcon(context: Context) : GuideArt(context) {

    /** One colour of the artwork: its mask, a harder copy for its sides, and how high it stands. */
    private class Layer(val face: Bitmap, val side: Bitmap, val color: Int, val wall: Int, val top: Int)

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val layers: List<Layer>
    private val plateColor: Int
    private val plateWall: Int
    private val glowColor: Int
    private val plateShape = MorphingShape(ExpressiveShapes.cookie12)
    private val platePath = Path()

    private val plane = Matrix()
    private val placed = Matrix()
    private val scratch = Matrix()
    private val from = FloatArray(8)
    private val to = FloatArray(8)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ColorUtils.setAlphaComponent(Color.WHITE, 46)
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private var sheenShader: RadialGradient? = null

    /** How far it leans, in degrees: top away from the viewer, and right side away. */
    private val leanX = Spring(START_X)
    private val leanY = Spring(START_Y)

    /** How far the layers stand off the plate: 0 flat against it, 1 at their own heights. */
    private val rise = Spring(0f)
    private val press = Spring(0f)
    private var wait = ENTER_AFTER

    private var touched = false
    private var aimX = 0f
    private var aimY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private val started = SystemClock.uptimeMillis()
    private var lastFrame = 0L

    // Worked out when the view is sized.
    private var cx = 0f
    private var cy = 0f
    private var plate = 0f
    private var half = 0f
    private var eye = 1f
    private var thick = 0f
    private var step = 0f
    private var glowRadius = 0f
    private var glowDrop = 0f

    // Worked out for each frame.
    private var sinX = 0f
    private var cosX = 1f
    private var sinY = 0f
    private var cosY = 1f
    private var zoom = 1f

    init {
        contentDescription = "Redmagic Control Center icon"
        val tints = tints()
        plateColor = tints[0]
        plateWall = ColorUtils.blendARGB(plateColor, Color.BLACK, WALL_SHADE)
        // A shadow behind it on a light page. On a dark one a shadow does not show, so it glows.
        val dark = ColorUtils.calculateLuminance(M3(context).surface) < 0.5
        glowColor = if (dark) ColorUtils.setAlphaComponent(tints[3], 64)
        else ColorUtils.setAlphaComponent(Color.BLACK, 60)
        // In the order the icon itself is put together, lowest first.
        layers = listOfNotNull(
            layer(R.mipmap.ic_launcher_panel, tints[4], TOP_SHIELD),
            layer(R.mipmap.ic_launcher_shield, tints[3], TOP_SHIELD),
            layer(R.mipmap.ic_launcher_robot, tints[2], TOP_ROBOT),
            layer(R.mipmap.ic_launcher_outline, tints[1], TOP_OUTLINE),
            layer(R.mipmap.ic_launcher_crest, tints[5], TOP_CREST)
        )
        if (GuideMotion.still(context)) {
            leanX.snap(REST_X)
            leanY.snap(REST_Y)
            rise.snap(1f)
        }
    }

    /**
     * The colours the launcher gives each part of the icon: the plate, the outline, the robot,
     * the shield, the panel and the crest. From the wallpaper on Android 12 and later, as
     * drawable-v31/ic_launcher_fg.xml has them, and the artwork's own before that.
     */
    private fun tints(): IntArray =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            intArrayOf(
                context.getColor(R.color.ic_launcher_background),
                context.getColor(android.R.color.system_accent1_50),
                context.getColor(android.R.color.system_accent1_400),
                context.getColor(android.R.color.system_accent1_200),
                context.getColor(android.R.color.system_neutral1_900),
                context.getColor(android.R.color.system_accent3_300)
            )
        } else {
            intArrayOf(
                context.getColor(R.color.ic_launcher_background),
                0xFFFDFDFD.toInt(), 0xFF58BC5A.toInt(), 0xFFD5F868.toInt(),
                0xFF000000.toInt(), 0xFFE71939.toInt()
            )
        }

    private fun layer(id: Int, color: Int, top: Int): Layer? = try {
        source(id)?.let { mask ->
            val (face, side) = coverage(mask)
            Layer(
                face = face,
                side = side,
                color = color,
                wall = ColorUtils.blendARGB(color, Color.BLACK, WALL_SHADE),
                top = top
            )
        }
    } catch (e: Exception) {
        // The icon is drawn without it. A picture is not worth losing the page for.
        com.elitedarkkaiser.redmagic.CrashLog.note(context, e)
        null
    }

    /** The largest copy of a mask the app carries: it is drawn far larger here than a launcher draws it. */
    private fun source(id: Int): Bitmap? {
        val large = runCatching {
            (resources.getDrawableForDensity(id, DisplayMetrics.DENSITY_XXXHIGH, null) as? BitmapDrawable)?.bitmap
        }.getOrNull()
        val bitmap = large ?: BitmapFactory.decodeResource(resources, id) ?: return null
        // One held by the graphics card cannot be drawn from into another bitmap.
        return if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    }

    /**
     * How much of each pixel [mask] covers, and nothing else: once for a layer's face, and once
     * with a harder edge for its sides.
     *
     * The masks are a picture pulled apart by colour, and each carries faint traces of its
     * neighbours' edges. Lying flat those traces are hidden under the neighbours. Stood at
     * different heights they would show, as thin lines hanging beside the edge they came from.
     * So ink is kept only where the layer's own solid ink is within [KEEP] pixels of it, and the
     * faintest of what is kept is dropped as well.
     */
    private fun coverage(mask: Bitmap): Pair<Bitmap, Bitmap> {
        val wide = mask.width
        val high = mask.height
        val pixels = IntArray(wide * high)
        mask.getPixels(pixels, 0, wide, 0, 0, wide, high)

        // Where the layer's own ink is, and a little to either side of it, a row at a time.
        val beside = BooleanArray(wide * high)
        for (y in 0 until high) {
            val row = y * wide
            var last = -KEEP - 1
            for (x in 0 until wide) {
                if (pixels[row + x] ushr 24 >= SOLID) last = x
                if (x - last <= KEEP) beside[row + x] = true
            }
            last = wide + KEEP
            for (x in wide - 1 downTo 0) {
                if (pixels[row + x] ushr 24 >= SOLID) last = x
                if (last - x <= KEEP) beside[row + x] = true
            }
        }

        val face = Bitmap.createBitmap(wide, high, Bitmap.Config.ALPHA_8)
        val side = Bitmap.createBitmap(wide, high, Bitmap.Config.ALPHA_8)
        val stride = face.rowBytes
        val faceInk = ByteArray(stride * high)
        val sideInk = ByteArray(stride * high)
        // Then the same up and down each column. What is near enough both ways is kept.
        val above = BooleanArray(high)
        for (x in 0 until wide) {
            var last = -KEEP - 1
            for (y in 0 until high) {
                if (beside[y * wide + x]) last = y
                above[y] = y - last <= KEEP
            }
            last = high + KEEP
            for (y in high - 1 downTo 0) {
                if (beside[y * wide + x]) last = y
                if (!above[y] && last - y > KEEP) continue
                val ink = pixels[y * wide + x] ushr 24
                faceInk[y * stride + x] = harder(ink, FACE_FROM)
                sideInk[y * stride + x] = harder(ink, SIDE_FROM)
            }
        }
        face.copyPixelsFromBuffer(ByteBuffer.wrap(faceInk))
        side.copyPixelsFromBuffer(ByteBuffer.wrap(sideInk))
        return face to side
    }

    /** [ink] with anything up to [from] dropped, and the rest stretched to fill what that leaves. */
    private fun harder(ink: Int, from: Int): Byte =
        if (ink <= from) 0 else ((ink - from) * 255 / (255 - from)).toByte()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize((HEIGHT_DP * density).toInt(), heightMeasureSpec)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cx = w / 2f
        cy = h / 2f
        plate = min(w, h) * PLATE_SHARE
        if (plate <= 0f) return
        half = plate * ART_SHARE / 2f
        eye = plate * EYE
        thick = plate * THICK
        step = plate * STEP
        plateShape.outline(platePath, scratch, 0f, 0f, plate, plate, 0f)
        rim.strokeWidth = RIM_DP * density
        glowRadius = plate * GLOW_SIZE
        glowDrop = plate * GLOW_DROP
        glow.shader = RadialGradient(
            0f, glowDrop, glowRadius,
            intArrayOf(glowColor, glowColor, ColorUtils.setAlphaComponent(glowColor, 0)),
            floatArrayOf(0f, GLOW_SOLID, 1f), Shader.TileMode.CLAMP
        )
        sheenShader = RadialGradient(
            0f, 0f, plate * SHEEN_SIZE,
            intArrayOf(
                ColorUtils.setAlphaComponent(Color.WHITE, 58),
                ColorUtils.setAlphaComponent(Color.WHITE, 14),
                ColorUtils.setAlphaComponent(Color.WHITE, 0)
            ),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) {
            // Not from where it left off: the time away would be taken in one stride.
            lastFrame = 0L
            invalidate()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Only on the icon. The room either side of it still scrolls the page.
                if (plate <= 0f || hypot(event.x - cx, event.y - cy) > plate * REACH) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                touched = true
                downX = event.x
                downY = event.y
                downAt = event.eventTime
                aim(event)
                UiHaptics.perform(this, UiHaptics.Kind.TICK)
            }
            MotionEvent.ACTION_MOVE -> if (touched) aim(event)
            MotionEvent.ACTION_UP -> {
                val tap = touched && event.eventTime - downAt < TAP_MS &&
                    hypot(event.x - downX, event.y - downY) < slop
                if (tap && !GuideMotion.still(context)) {
                    rise.velocity += POP
                    UiSounds.play(context, UiSounds.Sound.TICK)
                }
                touched = false
            }
            MotionEvent.ACTION_CANCEL -> touched = false
        }
        invalidate()
        return true
    }

    /** Leans it toward the finger: the side being pressed goes back. */
    private fun aim(event: MotionEvent) {
        val across = ((event.x - cx) / (plate / 2f)).coerceIn(-AIM_REACH, AIM_REACH) / AIM_REACH
        val down = ((event.y - cy) / (plate / 2f)).coerceIn(-AIM_REACH, AIM_REACH) / AIM_REACH
        aimY = across * MAX_LEAN
        aimX = -down * MAX_LEAN
    }

    override fun render(canvas: Canvas) {
        if (plate <= 0f) return
        val base = GuideMotion.spatial(context)
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else min((now - lastFrame) / 1000f, 0.05f)
        lastFrame = now

        if (touched) {
            leanX.target = aimX
            leanY.target = aimY
        } else if (base == null) {
            leanX.target = REST_X
            leanY.target = REST_Y
        } else {
            // Left alone, it goes slowly round a resting lean of its own.
            val seconds = (now - started) / 1000f
            leanX.target = REST_X + SWAY * sin(seconds * 0.9f)
            leanY.target = REST_Y + SWAY * 1.5f * cos(seconds * 0.6f)
        }
        press.target = if (touched) 1f else 0f
        if (base == null) {
            leanX.snap(leanX.target)
            leanY.snap(leanY.target)
            press.snap(press.target)
            rise.snap(1f)
        } else {
            // Close behind a finger, and loose once let go, which is where the wobble comes from.
            val pull = base.first * (if (touched) 2.2f else 0.55f)
            val damp = if (touched) max(base.second, 0.85f) else base.second
            leanX.step(dt, pull, damp)
            leanY.step(dt, pull, damp)
            press.step(dt, base.first * 2f, max(base.second, 0.7f))
            if (wait > 0f) {
                wait -= dt
            } else {
                rise.target = 1f
                rise.step(dt, base.first * 0.8f, base.second)
            }
        }

        val ax = Math.toRadians(leanX.value.toDouble()).toFloat()
        val ay = Math.toRadians(leanY.value.toDouble()).toFloat()
        sinX = sin(ax)
        cosX = cos(ax)
        sinY = sin(ay)
        cosY = cos(ay)
        val up = rise.value.coerceIn(0f, 1.8f)
        val lift = up * (1f - PRESS_SQUASH * press.value)
        zoom = (ENTER_SCALE + (1f - ENTER_SCALE) * min(up, 1.5f)) * (1f - PRESS_SHRINK * press.value)

        // Which way its face points, and so how much of the light it catches. The light is in
        // front of it, above and to the left.
        val nx = sinY
        val ny = -cosY * sinX
        val nz = cosY * cosX
        val shade = nx * LIGHT_X + ny * LIGHT_Y + nz * LIGHT_Z - LIGHT_Z

        // What it throws behind itself.
        if (setPlane(-plate * GLOW_BACK)) {
            canvas.save()
            canvas.concat(plane)
            canvas.drawCircle(0f, glowDrop, glowRadius, glow)
            canvas.restore()
        }

        // The plate, from its back to its face.
        fill.color = plateWall
        for (slice in 0 until PLATE_SLICES) {
            if (!setPlane(-thick * (1f - slice / PLATE_SLICES.toFloat()))) continue
            canvas.save()
            canvas.concat(plane)
            canvas.drawPath(platePath, fill)
            canvas.restore()
        }
        if (setPlane(0f)) {
            canvas.save()
            canvas.concat(plane)
            fill.color = lit(plateColor, shade)
            canvas.drawPath(platePath, fill)
            // A patch of shine that slides across the face as it turns.
            sheenShader?.let { shader ->
                scratch.setTranslate(
                    -plate * (SHEEN_LEFT + nx * SHEEN_TRAVEL), -plate * (SHEEN_UP + ny * SHEEN_TRAVEL)
                )
                shader.setLocalMatrix(scratch)
                sheen.shader = shader
                canvas.drawPath(platePath, sheen)
            }
            canvas.drawPath(platePath, rim)
            canvas.restore()
        }

        // The artwork, a slice at a time from the plate up. Each layer is there in every slice
        // up to its own height: in its darker shade below that, as its sides, and in its own
        // colour at the top. Nearer slices are drawn later, so they cover what is behind them.
        for (slice in 1..TOP_CREST) {
            if (!setPlane(slice * step * lift)) continue
            for (layer in layers) {
                if (layer.top < slice) continue
                val top = layer.top == slice
                val mask = if (top) layer.face else layer.side
                // From the mask's own pixels to the plane: centred, and at the artwork's size.
                placed.set(plane)
                placed.preScale(half * 2f / mask.width, half * 2f / mask.height)
                placed.preTranslate(-mask.width / 2f, -mask.height / 2f)
                ink.color = if (top) lit(layer.color, shade) else layer.wall
                canvas.drawBitmap(mask, placed, ink)
            }
        }

        if (base != null) postInvalidateOnAnimation()
    }

    /**
     * Sets [plane] to draw flat things as they lie [z] in front of the plate's face, or behind it
     * for a [z] below zero. The plate is turned about its upright axis, then about its level one,
     * and seen from [eye] in front of it. Four corners of the plane are put through that, and
     * where they land is all that is needed to place everything else on it. False if they land
     * somewhere nothing can be drawn to.
     */
    private fun setPlane(z: Float): Boolean {
        var at = 0
        for (corner in 0 until 4) {
            val x = if (corner == 0 || corner == 3) -half else half
            val y = if (corner < 2) -half else half
            from[at] = x
            from[at + 1] = y
            val x1 = x * cosY + z * sinY
            val z1 = -x * sinY + z * cosY
            val y2 = y * cosX - z1 * sinX
            val z2 = y * sinX + z1 * cosX
            val scale = zoom * eye / (eye - z2)
            to[at] = cx + x1 * scale
            to[at + 1] = cy + y2 * scale
            at += 2
        }
        return plane.setPolyToPoly(from, 0, to, 0, 4)
    }

    /** [color] as it looks facing more toward the light than straight ahead, or more away. */
    private fun lit(color: Int, shade: Float): Int =
        if (shade >= 0f) ColorUtils.blendARGB(color, Color.WHITE, min(shade * LIGHTEN, 0.3f))
        else ColorUtils.blendARGB(color, Color.BLACK, min(-shade * DARKEN, 0.4f))

    private companion object {
        const val HEIGHT_DP = 248f

        /**
         * The plate's width against the view's shorter side, and against that the width of the
         * square the artwork is drawn in. The artwork fills the middle of its square: the furthest
         * of it is 0.61 of the way from the middle to an edge. At 1.3 that is 0.4 of a plate from
         * the plate's middle, inside the dips of its edge, which come in to about 0.45.
         */
        const val PLATE_SHARE = 0.6f
        const val ART_SHARE = 1.3f

        /** In plate widths: how far off the eye is, how thick the plate is, and a slice of the artwork. */
        const val EYE = 3.2f
        const val THICK = 0.085f
        const val STEP = 0.0105f
        const val PLATE_SLICES = 8

        /** How many slices up each part of the artwork stands. */
        const val TOP_OUTLINE = 2
        const val TOP_ROBOT = 4
        const val TOP_SHIELD = 7
        const val TOP_CREST = 10

        /** Coverage this strong is a layer's own ink, and ink this many pixels from it is kept. */
        const val SOLID = 128
        const val KEEP = 2

        /** Coverage no stronger than this is left out of a layer's face, and out of its sides. */
        const val FACE_FROM = 40
        const val SIDE_FROM = 110

        /** How much darker a layer's sides are than its face. */
        const val WALL_SHADE = 0.42f

        /** In degrees: the furthest it leans, where it rests, how far it sways, and where it starts. */
        const val MAX_LEAN = 30f
        const val REST_X = 6f
        const val REST_Y = -10f
        const val SWAY = 3.5f
        const val START_X = 24f
        const val START_Y = -42f

        /** How far from its middle a touch still counts, in plate widths, and where the lean is at its most, in half plates. */
        const val REACH = 0.62f
        const val AIM_REACH = 1.3f

        /** Arriving: how long it waits for the page to open, and the size it grows from. */
        const val ENTER_AFTER = 0.28f
        const val ENTER_SCALE = 0.8f

        /** Held down, the layers sink this much and the whole thing shrinks this much. */
        const val PRESS_SQUASH = 0.35f
        const val PRESS_SHRINK = 0.04f

        /** A tap, and the push it gives the layers. */
        const val TAP_MS = 300L
        const val POP = 9f

        /** Which way the light comes from, and how much a face gains or loses by turning. */
        const val LIGHT_X = -0.38f
        const val LIGHT_Y = -0.55f
        const val LIGHT_Z = 0.74f
        const val LIGHTEN = 0.6f
        const val DARKEN = 0.4f

        /** The shadow or glow behind it, in plate widths: how far back, how big, how far down, how much of it is solid. */
        const val GLOW_BACK = 0.2f
        const val GLOW_SIZE = 0.68f
        const val GLOW_DROP = 0.05f
        const val GLOW_SOLID = 0.62f

        /** The shine on the plate, in plate widths: its size, where it rests, and how far it travels. */
        const val SHEEN_SIZE = 0.9f
        const val SHEEN_LEFT = 0.16f
        const val SHEEN_UP = 0.2f
        const val SHEEN_TRAVEL = 1.1f
        const val RIM_DP = 1.2f
    }
}

/** Settings' About page: the icon, what the app is, and whose work is in it. */
internal object AboutPage {

    private class Credit(
        val name: String,
        val by: String,
        val what: String,
        val glyph: String,
        val url: String
    )

    /** README.md's credits, and the projects the app's look was modelled on. */
    private val credits = listOf(
        Credit("Redmagic Control Center", "austineyoung2000", "The original project",
            Icons.LOGO, "https://github.com/austineyoung2000/Redmagic-Control-Center"),
        Credit("Redmagic 11 Toolbox", "austineyoung2000", "Game trigger mapping, profile storage, vendor behavior, LED dimming",
            Icons.TRIGGERS, "https://github.com/austineyoung2000/Redmagic-11-Toolbox"),
        Credit("FixRedMagicWindow", "Gio470", "Floating window hooks",
            Icons.WINDOW, "https://github.com/Gio470/FixRedMagicWindow"),
        Credit("Global icon pack", "RichardLuo0", "Global icon pack",
            Icons.ICON_PACK_MASTER, "https://github.com/RichardLuo0/global-icon-pack-android"),
        Credit("ColorBlendr", "Mahmud0808", "System theme recolouring",
            Icons.COLOR_PALETTE, "https://github.com/Mahmud0808/ColorBlendr"),
        Credit("TaskManager", "RohitKushvaha01", "Processor and memory readings",
            Icons.PROCESSES, "https://github.com/RohitKushvaha01/TaskManager"),
        Credit("essentials", "sameerasw", "Edge blur and the floating back bar",
            Icons.BLUR, "https://github.com/sameerasw/essentials"),
        Credit("YukiSU", "Rouyashiki", "Motion intensity presets",
            Icons.MOTION, "https://github.com/Rouyashiki/YukiSU"),
        Credit("NubiaToolkit", "khanhnguyen9872", "Hardware node reference",
            Icons.HARDWARE, "https://github.com/khanhnguyen9872/NubiaToolkit"),
        Credit("Morphe Manager", "MorpheApp", "Background animations and card drawer",
            Icons.BACKGROUND, "https://github.com/MorpheApp/morphe-manager"),
        Credit("Murine launcher", "alesimula", "UI patterns",
            Icons.LAYOUTS, "https://github.com/alesimula/Murine-launcher"),
        Credit("NPatch", "Gio470", "Glass bottom bar",
            Icons.GLASS, "https://github.com/Gio470/NPatch"),
        Credit("ReSukiSU", "ReSukiSU", "Key point slider and card style (GPL-3.0)",
            Icons.CONFIGURE, "https://github.com/ReSukiSU/ReSukiSU"),
        Credit("Iconify", "Mahmud0808", "Model for Settings and the setup guide",
            Icons.APP_LIST, "https://github.com/Mahmud0808/Iconify"),
        Credit("WallMan", "Colorata", "Idea for the tilting icon",
            Icons.PREVIEW, "https://gitlab.com/colorata/wallman"),
        Credit("Font Awesome Free", "Fonticons", "Icons",
            Icons.FEATHER, "https://github.com/FortAwesome/Font-Awesome")
    )

    fun build(page: LinearLayout, activity: Activity, m3: M3) {
        page.addView(hero(activity, m3))

        val version = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
        val phone = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
        page.addView(m3.groupHeader("App"))
        page.addView(m3.row(
            title = "Version",
            supporting = version,
            glyph = Icons.INFO,
            onClick = {
                copy(activity, "${activity.getString(R.string.app_name)} $version\n$phone")
            }
        ))
        page.addView(m3.row(title = "Package", supporting = activity.packageName, glyph = Icons.APP_LIST))
        page.addView(m3.row(
            title = "Built for",
            supporting = "RedMagic 10 Pro (NX789J) on RedMagic OS",
            glyph = Icons.HARDWARE
        ))
        page.addView(m3.row(title = "This phone", supporting = phone, glyph = Icons.SOFTWARE))

        page.addView(m3.groupHeader("Credits"))
        for (credit in credits) {
            page.addView(m3.row(
                title = credit.name,
                supporting = "${credit.by} · ${credit.what}",
                glyph = credit.glyph,
                onClick = { openLink(activity, credit.url) }
            ))
        }

        page.addView(m3.groupHeader("Licenses"))
        page.addView(m3.row(
            title = "Font Awesome Free",
            supporting = "Icons CC BY 4.0, font SIL OFL 1.1",
            glyph = Icons.DISCLAIMER,
            onClick = {
                showText(activity, "Font Awesome Free", reflow(read(activity, "FONT_AWESOME_LICENSE.txt")))
            }
        ))
    }

    private fun hero(activity: Activity, m3: M3): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(TiltIcon(activity), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        addView(TextView(activity).apply {
            text = activity.getString(R.string.app_name)
            m3.styleText(this, M3.Type.headlineSmall, m3.onSurface, bold = true)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        addView(TextView(activity).apply {
            text = "Root hardware and system control for the RedMagic 10 Pro on RedMagic OS."
            m3.styleText(this, M3.Type.bodyMedium, m3.onSurfaceVariant)
            gravity = Gravity.CENTER
            setPadding(m3.dp(M3.Space.lg), m3.dp(M3.Space.xxs), m3.dp(M3.Space.lg), m3.dp(M3.Space.xs))
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    private fun copy(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Redmagic Control Center version", text))
        UiToast.success(context, "Version copied")
    }

    private fun openLink(activity: Activity, url: String) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { UiToast.error(activity, "No app can open this link") }
    }

    private fun read(activity: Activity, asset: String): String =
        runCatching { activity.assets.open(asset).bufferedReader().use { it.readText() } }
            .getOrDefault("")

    /** Text wrapped by hand to a fixed width, with those line ends taken out so it wraps to the screen. */
    private fun reflow(text: String): String = text
        .replace("\r\n", "\n")
        .replace(Regex("-{20,}"), "----------------")
        .replace(Regex("(?<!\n)\n(?!\n)"), " ")
        .replace(Regex("[ \t]{2,}"), " ")
        .trim()

    /** A page of plain text, for a license. */
    private fun showText(activity: Activity, title: String, vararg parts: String) {
        val text = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
        if (text.isEmpty()) {
            UiToast.error(activity, "Couldn't open that license")
            return
        }
        val m3 = M3(activity)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(M3Dialog.header(activity, title, glyph = Icons.DISCLAIMER))
            addView(TextView(activity).apply {
                this.text = text
                m3.styleText(this, M3.Type.bodySmall, m3.onSurfaceVariant)
                setTextIsSelectable(true)
                setPadding(m3.dp(M3.Space.xs), m3.dp(M3.Space.xs), m3.dp(M3.Space.xs), m3.dp(M3.Space.lg))
            })
        }
        M3Dialog.show(activity, M3Dialog.panel(activity).apply {
            addView(M3Dialog.scroll(activity, content), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
        })
    }
}
