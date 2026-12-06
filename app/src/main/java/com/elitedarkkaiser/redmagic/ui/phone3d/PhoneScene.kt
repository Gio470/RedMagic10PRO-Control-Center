package com.elitedarkkaiser.redmagic.ui.phone3d

import android.opengl.Matrix
import com.elitedarkkaiser.redmagic.FanLedCycle
import com.elitedarkkaiser.redmagic.HardwareController
import com.elitedarkkaiser.redmagic.state.LedState
import com.elitedarkkaiser.redmagic.ui.MotionPrefs
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * What the phone model is doing from one frame to the next: where it is seen from, how fast its fan
 * turns, what its lights show, and where its Magic Key sits. [step] moves all of it on and fills in
 * a [Frame] to draw.
 *
 * scripts/phone_preview.html does the same in a browser. Keep the two in step.
 */
internal class PhoneScene {
    /**
     * Where the phone is looked at from, standing upright. Angles are degrees and [focus] is in the
     * phone's own millimetres, from make_phone_model.py; [fitW] by [fitH] is what has to stay in
     * view round it, and the sways are how far the phone drifts while it is left alone.
     */
    enum class Shot(
        val yaw: Float, val pitch: Float, val focus: FloatArray,
        val fitW: Float, val fitH: Float, val swayYaw: Float, val swayPitch: Float,
    ) {
        /** The whole back. */
        OVERVIEW(200f, 7f, floatArrayOf(0f, 0f, 0f), 100f, 184f, 6f, 2.5f),
        FAN(192f, 5f, floatArrayOf(27f, 38.3f, -4.45f), 28f, 20.5f, 4f, 2f),
        LOGO(188f, 4f, floatArrayOf(24.4f, -67.8f, -4.45f), 46f, 27f, 4f, 2f),

        /** The X by the cameras, which lights with the badge. */
        EMBLEM(172f, 4f, floatArrayOf(-21f, 62.5f, -4.45f), 40f, 24f, 4f, 2f),

        /** The Magic Key, on the right side. */
        KEY(246f, 4f, floatArrayOf(35f, -19.29f, -4.45f), 24f, 17f, 3f, 1.5f),

        /** The shoulder trigger nearer the cameras, on that side too. */
        TRIGGER(250f, 4f, floatArrayOf(36f, 67.71f, -2f), 26f, 22f, 3f, 1.5f),

        /** That side from end to end, with both triggers on it. */
        TRIGGERS(238f, 5f, floatArrayOf(22f, 0f, 0f), 64f, 176f, 4f, 2f),
        FRONT(-20f, 7f, floatArrayOf(0f, 0f, 0f), 100f, 184f, 6f, 2.5f),
    }

    /** One frame's worth of what the renderer hands the shader. */
    class Frame {
        /** The phone's own millimetres to the studio's metres. */
        val place = FloatArray(16)
        val viewProj = FloatArray(16)

        /** Where it is seen from, in the studio's metres. */
        val eye = FloatArray(3)

        /** Four colours, one for each quarter of the fan's ring. */
        val fan = FloatArray(12)
        var fanLevel = 0f
        var fanTurn = 0f
        var fanComet = 0f
        val logo = FloatArray(3)
        var logoLevel = 0f
        val trigger = FloatArray(3)
        var triggerLevel = 0f
        var blur = 0f
        var blurTurn = 0f
        var rotorDegrees = 0f

        /** How far along its slot the Magic Key is: 0 where it rests, 1 pushed towards the cameras. */
        var key = 0f

        /** Whether the next frame will differ from this one. */
        var moving = false
    }

    /** Lights to show in place of the phone's own: what a picker is choosing. Null follows the phone. */
    @Volatile var fanLedOverride: LedState? = null
    @Volatile var logoLedOverride: LedState? = null
    @Volatile var shoulderLedOverride: LedState? = null

    /** The rotation the fan's light runs when its colour is [FanLedCycle.CYCLE_COLOR]. */
    @Volatile var cycleColors: List<Int> = FanLedCycle.DEFAULT_COLORS
    @Volatile var cycleMs = FanLedCycle.DEFAULT_SPEED_MS

    /** The view it rests in. */
    @Volatile var home = Shot.OVERVIEW

    /** Whether it turns to look at a light or the fan when one is switched. */
    @Volatile var follow = false
    @Volatile var motion = MotionPrefs.Preset.Q_BOUNCY

    private var time = 0.0
    private var spin = 0f
    private var rotor = 0f
    private var blurTurn = 0f

    private var fanGlow = 0f
    private var logoGlow = 0f
    private var triggerGlow = 0f
    private var fanEffect = "steady"
    private var logoEffect = "steady"
    private var triggerEffect = "steady"
    private var fanPattern = false
    private val fanColours = FloatArray(12)
    private val logoColour = FloatArray(3)
    private val triggerColour = FloatArray(3)
    private val quarters = HashMap<Int, FloatArray>()

    // The Magic Key's place in its slot, where it is going, and how fast.
    private var key = 0f
    private var keyGoal = 0f
    private var keySpeed = 0f
    private var keyShown = false
    private var keyWaitsUntil = 0.0

    /** yaw, pitch, the focus, the distance, and the two sways. */
    private var pose: FloatArray? = null
    private val velocity = FloatArray(POSE)
    private val target = FloatArray(POSE)

    // What the hand has done to the view, on top of the shot it rests in: turned it, brought it
    // nearer, pushed it aside. All of it stays until a tap puts the phone back.
    private var userYaw = 0f
    private var userPitch = 0f
    private var yawSpeed = 0f
    private var pitchSpeed = 0f

    /** How many times nearer than the shot stands. */
    private var zoom = 1f

    /** How far aside, in heights of the view. */
    private var panX = 0f
    private var panY = 0f
    private var held = false
    private var returning = false

    /** What the drift keeps time by, which stops while the phone is held. */
    private var drift = 0f

    /** The furthest and nearest it could be shown in the last frame, as [zoom] counts them. */
    private var zoomLow = 0.5f
    private var zoomHigh = 2f

    private var followShot = Shot.OVERVIEW
    private var followUntil = 0.0
    private var seenFanLed: LedState? = null
    private var seenLogoLed: LedState? = null
    private var seenShoulderLed: LedState? = null
    private var seenTurning = false
    private var seenKeyUp: Boolean? = null

    // ---- The hand ----

    @Synchronized fun grab() {
        held = true
        returning = false
        yawSpeed = 0f
        pitchSpeed = 0f
        followUntil = 0.0
    }

    /** Stops it coasting, as a finger put on it does, and says whether it was. */
    @Synchronized fun halt(): Boolean {
        val coasting = yawSpeed != 0f || pitchSpeed != 0f
        yawSpeed = 0f
        pitchSpeed = 0f
        return coasting
    }

    /** Round and over, in degrees, and how fast the hand was going. */
    @Synchronized fun turn(yaw: Float, pitch: Float, yawPerSecond: Float, pitchPerSecond: Float) {
        userYaw += yaw
        userPitch += pitch
        yawSpeed = yawPerSecond.coerceIn(-SPIN, SPIN)
        pitchSpeed = pitchPerSecond.coerceIn(-SPIN, SPIN)
    }

    /**
     * Nearer by [factor], about the point at ([x], [y]): heights of the view from its middle, to
     * the right and up. What was under that point stays under it.
     */
    @Synchronized fun zoomBy(factor: Float, x: Float, y: Float) {
        // From where it is shown, which is further off than was asked for while it is edge on.
        val from = min(zoom, zoomHigh)
        val to = (from * factor).coerceIn(zoomLow, zoomHigh)
        val ratio = to / from
        panX = x + (panX - x) * ratio
        panY = y + (panY - y) * ratio
        zoom = to
    }

    /** Aside, in heights of the view. */
    @Synchronized fun move(x: Float, y: Float) {
        panX += x
        panY += y
    }

    @Synchronized fun release() {
        held = false
        if (motion == MotionPrefs.Preset.OFF) {
            yawSpeed = 0f
            pitchSpeed = 0f
        }
    }

    /** A tap puts a phone that has been moved back where it rests, and takes one that has not on to its next view. */
    @Synchronized fun tap(between: List<Shot>) {
        if (displaced()) returning = true
        else home = between[(between.indexOf(home) + 1) % between.size]
        followUntil = 0.0
    }

    private fun displaced() = abs(shortWay(userYaw)) > 1f || abs(userPitch) > 1f ||
        abs(zoom - 1f) > 0.02f || abs(panX) > 0.01f || abs(panY) > 0.01f

    /** Turns to [shot] for a moment, as it does by itself for whatever was just switched. */
    @Synchronized fun look(shot: Shot) = lookAt(shot)

    /**
     * The colours [state] lights its part in, for a legend beside the model: one, or the four of a
     * pattern going round from the top left. Only the fan's light has patterns, so [fan] says
     * whether it is that one.
     */
    fun coloursOf(state: LedState, fan: Boolean): List<Int> {
        val colour = if (fan) colourOf(state) else state.color
        val pattern = HardwareController.FAN_LED_PATTERNS.firstOrNull { it.first == colour }?.second
        val ids = when {
            fan && colour == FanLedCycle.CYCLE_COLOR -> cycleColors.ifEmpty { FanLedCycle.DEFAULT_COLORS }.take(4)
            fan && pattern != null && pattern.size >= 4 -> listOf(pattern[0], pattern[1], pattern[3], pattern[2])
            else -> listOf(colour)
        }
        // What the model falls back on for an id it does not know: red on the fan, green elsewhere.
        return ids.map { 0xFF000000.toInt() or (PALETTE[it] ?: PALETTE.getValue(if (fan) 1 else 5)) }
    }

    // ---- One frame ----

    @Synchronized fun step(dt: Float, aspect: Float, scale: Float, out: Frame) {
        time += dt
        val t = (time % 10000.0).toFloat()

        // The fan gathers speed quicker than it loses it. Its real speed, where the poll has read
        // one since it was last set; its level until then.
        val turning = PhoneLive.fanOn && PhoneLive.fanLevel > 0
        val want = if (!turning) 0f else {
            PhoneLive.rpm?.takeIf { it > 0 }?.let { (it / MAX_RPM).coerceIn(0.12f, 1f) } ?: (PhoneLive.fanLevel / 5f)
        }
        spin += (want - spin) * (1f - exp(-dt / if (want > spin) 0.5f else 1.3f))
        val pace = if (spin > 0.001f) spin.pow(0.6f) else 0f
        rotor = (rotor + dt * 0.9f * pace) % 1f
        blurTurn = (blurTurn + dt * 2.3f * pace) % 1f

        // Lights fade in and out rather than cut, and change colour the same way.
        val fanLed = fanLedOverride ?: PhoneLive.fanLed
        val logoLed = logoLedOverride ?: PhoneLive.logoLed
        val shoulderLed = shoulderLedOverride ?: PhoneLive.shoulderLed
        val fade = 1f - exp(-dt / 0.12f)
        val fanOn = if (fanLed.enabled) 1f else 0f
        val logoOn = if (logoLed.enabled) 1f else 0f
        val triggerOn = if (shoulderLed.enabled) 1f else 0f
        var coloursMoving = false
        var cycling = false
        if (fanLed.enabled) {
            fanEffect = effectOf(fanLed)
            var colour = colourOf(fanLed)
            if (colour == FanLedCycle.CYCLE_COLOR) {
                val list = cycleColors.ifEmpty { FanLedCycle.DEFAULT_COLORS }
                colour = list[(floor(time / (cycleMs / 1000.0)).toLong() % list.size).toInt()]
                cycling = true
            }
            fanPattern = HardwareController.FAN_LED_PATTERNS.any { it.first == colour }
            val wanted = quarters.getOrPut(colour) { quartersOf(colour) }
            val blend = if (fanGlow < 0.05f) 1f else 1f - exp(-dt / 0.08f)
            for (i in 0 until 12) {
                if (abs(wanted[i] - fanColours[i]) > 0.003f) coloursMoving = true
                fanColours[i] += (wanted[i] - fanColours[i]) * blend
            }
        }
        if (logoLed.enabled) {
            logoEffect = effectOf(logoLed)
            linear(PALETTE[logoLed.color] ?: PALETTE.getValue(5), logoColour, 0)
        }
        if (shoulderLed.enabled) {
            triggerEffect = effectOf(shoulderLed)
            linear(PALETTE[shoulderLed.color] ?: PALETTE.getValue(5), triggerColour, 0)
        }
        fanGlow += (fanOn - fanGlow) * fade
        logoGlow += (logoOn - logoGlow) * fade
        triggerGlow += (triggerOn - triggerGlow) * fade

        // Something switched: go and look at it for a moment.
        val still = motion == MotionPrefs.Preset.OFF
        val keyUp = PhoneLive.magicKeyUp
        if (follow && seenFanLed != null && !held) {
            if (shoulderLed.enabled != seenShoulderLed?.enabled || (shoulderLed.enabled && shoulderLed != seenShoulderLed)) lookAt(Shot.TRIGGER)
            if (fanLed.enabled != seenFanLed?.enabled || (fanLed.enabled && effectOf(fanLed) != effectOf(seenFanLed!!))) lookAt(Shot.FAN)
            if (logoLed.enabled != seenLogoLed?.enabled || (logoLed.enabled && logoLed != seenLogoLed)) lookAt(Shot.LOGO)
            if (turning != seenTurning) lookAt(Shot.FAN)
            // Not the first reading of it, which is no one's doing.
            if (keyUp != null && seenKeyUp != null && keyUp != seenKeyUp) {
                // The key waits for the view to get there, or it would be over before it was seen.
                if ((if (time < followUntil) followShot else home) != Shot.KEY) keyWaitsUntil = time + KEY_WAIT
                lookAt(Shot.KEY)
            }
        }
        seenFanLed = fanLed
        seenLogoLed = logoLed
        seenShoulderLed = shoulderLed
        seenTurning = turning
        seenKeyUp = keyUp

        // The Magic Key snaps from one end of its slot to the other, as it does under a thumb.
        val keyWanted = if (keyUp == true) 1f else 0f
        if (still || !keyShown) {
            key = keyWanted
            keyGoal = keyWanted
            keySpeed = 0f
            keyShown = true
        } else {
            if (time >= keyWaitsUntil) keyGoal = keyWanted
            var left = dt
            while (left > 0f) {
                val h = minOf(left, 1f / 120f)
                keySpeed += (-KEY_SNAP * KEY_SNAP * (key - keyGoal) - 1.4f * KEY_SNAP * keySpeed) * h
                key += keySpeed * h
                left -= h
            }
            if (abs(key - keyGoal) < 0.001f && abs(keySpeed) < 0.02f) {
                key = keyGoal
                keySpeed = 0f
            }
        }

        // The view: a spring towards the shot, the hand's turn on top, and a slow drift.
        val shot = if (time < followUntil) followShot else home
        val half = tan(Math.toRadians(FOV / 2.0)).toFloat()
        target[0] = shot.yaw; target[1] = shot.pitch
        target[2] = shot.focus[0]; target[3] = shot.focus[1]; target[4] = shot.focus[2]
        target[5] = max(shot.fitH / 2f / half, shot.fitW / 2f / (half * aspect))
        target[6] = if (still) 0f else shot.swayYaw
        target[7] = if (still) 0f else shot.swayPitch
        val p = pose ?: target.copyOf().also {
            // It arrives turning, from further off.
            if (!still) { it[0] -= 140f; it[5] *= 1.3f }
            pose = it
        }
        if (still) {
            target.copyInto(p)
        } else {
            val omega = if (motion == MotionPrefs.Preset.Q_BOUNCY) 6.5f else 5.5f
            val damping = if (motion == MotionPrefs.Preset.Q_BOUNCY) 0.62f else 1f
            var left = dt
            while (left > 0f) {
                val h = minOf(left, 1f / 120f)
                for (i in 0 until POSE) {
                    velocity[i] += (-omega * omega * (p[i] - target[i]) - 2f * damping * omega * velocity[i]) * h
                    p[i] += velocity[i] * h
                }
                left -= h
            }
        }
        // The hand's part. Let go, the phone coasts to a stop and stays where it was left.
        if (!held) {
            userYaw += yawSpeed * dt
            userPitch += pitchSpeed * dt
            val slow = exp(-dt / 0.35f)
            yawSpeed *= slow
            pitchSpeed *= slow
            if (abs(yawSpeed) < 0.5f) yawSpeed = 0f
            if (abs(pitchSpeed) < 0.5f) pitchSpeed = 0f
            drift += dt
        }
        if (returning) {
            yawSpeed = 0f
            pitchSpeed = 0f
            // The short way round.
            userYaw = shortWay(userYaw)
            val keep = if (still) 0f else exp(-dt / 0.22f)
            userYaw *= keep
            userPitch *= keep
            panX *= keep
            panY *= keep
            zoom = zoom.pow(keep)
            if (abs(userYaw) < 0.05f && abs(userPitch) < 0.05f && abs(zoom - 1f) < 0.002f &&
                abs(panX) < 0.0005f && abs(panY) < 0.0005f
            ) {
                userYaw = 0f; userPitch = 0f; panX = 0f; panY = 0f; zoom = 1f
                returning = false
            }
        }
        // No nearer than the glass, no further than a little past the whole phone, and never over
        // the top of it.
        val reach = max(p[5], 1f)
        zoomLow = reach / (FAR * max(Shot.OVERVIEW.fitH / 2f / half, Shot.OVERVIEW.fitW / 2f / (half * aspect)))
        zoom = zoom.coerceIn(zoomLow, max(zoomLow, reach / NEAR))
        val tilt = userPitch.coerceIn(-TILT - p[1], TILT - p[1])
        if (tilt != userPitch) pitchSpeed = 0f
        userPitch = tilt

        // The drift is in degrees, so it is eased off as the phone comes nearer.
        val calm = min(1f, 1f / zoom)
        val yaw = p[0] + userYaw + p[6] * calm * sin(drift * 0.55f)
        val pitch = p[1] + userPitch + p[7] * calm * sin(drift * 0.41f + 1.3f)
        Matrix.setIdentityM(out.place, 0)
        Matrix.rotateM(out.place, 0, pitch, 1f, 0f, 0f)
        Matrix.rotateM(out.place, 0, yaw, 0f, 1f, 0f)
        Matrix.scaleM(out.place, 0, scale, scale, scale)
        Matrix.translateM(out.place, 0, -p[2], -p[3], -p[4])
        // The eye keeps clear of the phone however it is turned: it backs off along its own line
        // until it is out of a box a little bigger than the phone's, and comes back as that allows.
        val lineX = -2f * panX * half
        val lineY = -2f * panY * half
        var clear = Float.MAX_VALUE
        for (axis in 0 until 3) {
            val along = (out.place[axis * 4] * lineX + out.place[axis * 4 + 1] * lineY + out.place[axis * 4 + 2]) / scale
            if (abs(along) < 1e-5f) continue
            val wall = if (along > 0f) BODY[axis] + GAP else -BODY[axis] - GAP
            clear = min(clear, (wall - p[2 + axis]) / along)
        }
        val nearest = max(NEAR, clear)
        zoomHigh = max(zoomLow, reach / nearest)
        val eye = max(reach / zoom, nearest) * scale
        // How much of the studio the height of the view takes in, out where the phone is.
        val span = 2f * eye * half

        // It can be pushed aside only as far as leaves some of it in view. Where the corners of its
        // box fall says how far that is.
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var low = Float.MAX_VALUE
        var high = -Float.MAX_VALUE
        for (corner in 0 until 8) {
            val x = if (corner and 1 == 0) -BODY[0] else BODY[0]
            val y = if (corner and 2 == 0) -BODY[1] else BODY[1]
            val z = if (corner and 4 == 0) -BODY[2] else BODY[2]
            val across = (out.place[0] * x + out.place[4] * y + out.place[8] * z + out.place[12]) / span
            val up = (out.place[1] * x + out.place[5] * y + out.place[9] * z + out.place[13]) / span
            left = min(left, across)
            right = max(right, across)
            low = min(low, up)
            high = max(high, up)
        }
        panX = within(panX, KEEP - aspect / 2f - right, aspect / 2f - KEEP - left)
        panY = within(panY, KEEP - 0.5f - high, 0.5f - KEEP - low)

        out.eye[0] = -panX * span
        out.eye[1] = -panY * span
        out.eye[2] = eye
        // The whole phone stays between the near and far planes, wherever on it the view is centred.
        val depth = eye - out.place[14]
        Matrix.perspectiveM(out.viewProj, 0, FOV, aspect, max(0.004f, depth - 0.095f), depth + 0.095f)
        Matrix.translateM(out.viewProj, 0, panX * span, panY * span, -eye)

        fanColours.copyInto(out.fan)
        out.fanLevel = fanGlow * level(fanEffect, t)
        out.fanTurn = if (fanEffect == "flow") (t * 0.45f) % 1f else 0f
        out.fanComet = if (fanEffect == "flow" && !fanPattern) 1f else 0f
        logoColour.copyInto(out.logo)
        out.logoLevel = logoGlow * level(logoEffect, t)
        triggerColour.copyInto(out.trigger)
        out.triggerLevel = triggerGlow * level(triggerEffect, t)
        out.blur = 0.8f * ((spin - 0.04f) / 0.7f).coerceIn(0f, 1f)
        out.blurTurn = blurTurn
        out.rotorDegrees = rotor * 360f
        out.key = key

        // With motion off nothing drifts, so frames are only owed while something is changing.
        out.moving = !still || held || returning || yawSpeed != 0f || pitchSpeed != 0f || time < followUntil ||
            spin > 0.002f || abs(want - spin) > 0.002f || key != keyWanted || keySpeed != 0f ||
            abs(fanOn - fanGlow) > 0.01f || abs(logoOn - logoGlow) > 0.01f || abs(triggerOn - triggerGlow) > 0.01f ||
            (fanGlow > 0.01f && (fanEffect != "steady" || cycling || coloursMoving)) ||
            (logoGlow > 0.01f && logoEffect != "steady") || (triggerGlow > 0.01f && triggerEffect != "steady")
    }

    private fun lookAt(shot: Shot) {
        followShot = shot
        followUntil = time + 3.0
        // A light cannot be shown from wherever the hand left the phone.
        if (displaced()) returning = true
    }

    private companion object {
        const val FOV = 20f
        const val POSE = 8

        /** How quick the Magic Key's spring is, and how long it gives the view to reach it, in seconds. */
        const val KEY_SNAP = 18f
        const val KEY_WAIT = 0.55

        /**
         * The nearest what is looked at comes, in millimetres, and the furthest it goes, in
         * distances that show the whole phone.
         */
        const val NEAR = 45f
        const val FAR = 1.5f

        /** How near the eye comes to any part of the phone, in millimetres. */
        const val GAP = 12f

        /** How far it tips over, in degrees, and the fastest a flick sends it, in degrees a second. */
        const val TILT = 80f
        const val SPIN = 720f

        /** How much of the view's height the phone's box has to stay inside by. */
        const val KEEP = 0.2f

        /** Half the phone's size in millimetres, from make_phone_model.py. */
        val BODY = floatArrayOf(38.07f, 81.71f, 4.45f)

        fun shortWay(degrees: Float) = ((degrees + 180f) % 360f + 360f) % 360f - 180f

        /** [value] kept from [low] to [high], or midway where a view too small has let them cross. */
        fun within(value: Float, low: Float, high: Float) =
            if (low > high) (low + high) / 2f else value.coerceIn(low, high)

        /** The fan's top speed, from the phone's specifications. */
        const val MAX_RPM = 23000f

        /** The LED colours by id, as the pickers show them. */
        val PALETTE = mapOf(
            1 to 0xFF0000, 3 to 0xFF8C00, 4 to 0xFFD600, 5 to 0x00E676,
            6 to 0x00E5FF, 7 to 0x1565FF, 8 to 0xA020F0, 9 to 0xFF69B4,
        )

        fun linear(rgb: Int, out: FloatArray, at: Int) {
            out[at] = ((rgb shr 16 and 255) / 255f).pow(2.2f)
            out[at + 1] = ((rgb shr 8 and 255) / 255f).pow(2.2f)
            out[at + 2] = ((rgb and 255) / 255f).pow(2.2f)
        }

        /** A saved "preset:0x300210N" is the Nth four-colour pattern, flowing. */
        fun effectOf(state: LedState) = if (state.effect.startsWith("preset:")) "flow" else state.effect

        fun colourOf(state: LedState) =
            if (state.effect.startsWith("preset:")) 100 + (state.effect.last().digitToIntOrNull() ?: 1) else state.color

        /**
         * The ring's four quarters for a colour id. A pattern's colours come in the order the
         * swatches draw them, top left, top right, bottom left, bottom right; the ring wants them
         * going round.
         */
        fun quartersOf(colour: Int): FloatArray {
            val pattern = HardwareController.FAN_LED_PATTERNS.firstOrNull { it.first == colour }?.second
            val ids = if (pattern != null && pattern.size >= 4) listOf(pattern[0], pattern[1], pattern[3], pattern[2])
            else List(4) { colour }
            return FloatArray(12).also { out ->
                // What the hardware does with an id it does not know: red.
                ids.forEachIndexed { i, id -> linear(PALETTE[id] ?: PALETTE.getValue(1), out, i * 3) }
            }
        }

        /** How bright an effect is [t] seconds in. */
        fun level(effect: String, t: Float): Float = when (effect) {
            "breathe" -> 0.06f + 0.94f * (0.5f - 0.5f * cos(2f * Math.PI.toFloat() * t / 3.2f)).pow(1.5f)
            "flashing" -> if (t % 0.9f < 0.45f) 1f else 0f
            "burst" -> {
                val p = t % 1.6f
                max(exp(-9f * p), if (p > 0.22f) exp(-9f * (p - 0.22f)) else 0f)
            }
            else -> 1f
        }
    }
}
