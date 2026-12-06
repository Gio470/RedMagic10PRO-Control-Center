package com.elitedarkkaiser.redmagic.ui.phone3d

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Draws [scene] into a TextureView's surface with OpenGL ES 3, on a thread of its own and only
 * while there is something to show: it stops asking for frames once the scene says it is still,
 * and [wake] starts it again.
 *
 * One renderer lasts as long as one surface. Everything that touches GL runs on its thread; the
 * rest of the app talks to it through the calls below, from the main thread.
 */
internal class PhoneRenderer(
    context: Context,
    private val scene: PhoneScene,
    surface: SurfaceTexture,
    width: Int,
    height: Int,
    private val events: Events,
) : Choreographer.FrameCallback {
    interface Events {
        /** The first frame is on screen. */
        fun onFirstFrame()

        /** It cannot draw on this phone, or stopped being able to. Nothing more will be drawn. */
        fun onFailed(error: Throwable)
    }

    private val assets = context.applicationContext.assets
    private val thread = HandlerThread("PhoneRenderer").apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    // Everything from here on belongs to the renderer's thread.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var width = width
    private var height = height
    private var ready = false
    private var running = false
    private var scheduled = false
    private var skipped = false
    private var shown = false
    private var lastVsync = 0L
    private var lastDraw = 0L

    private var program = 0
    private val uniforms = HashMap<String, Int>()
    private var model: PhoneModel? = null
    private var arrays = IntArray(0)
    private val frame = PhoneScene.Frame()
    private val local = FloatArray(16)
    private val world = FloatArray(16)
    private var rotorAt = FloatArray(3)

    init {
        handler.post {
            try {
                openEgl(surface)
                program = link(text("phone3d/phone.vert"), text("phone3d/phone.frag"))
                UNIFORMS.forEach { uniforms[it] = GLES30.glGetUniformLocation(program, it) }
                val loaded = PhoneModel.read(assets.open("phone3d/rm10pro.glb").use { it.readBytes() })
                upload(loaded)
                picture("phone3d/screen.jpg")
                model = loaded
                rotorAt = loaded.nodes[PhoneModel.ROTOR] ?: rotorAt
                ready = true
                schedule()
            } catch (error: Throwable) {
                fail(error)
            }
        }
    }

    // ---- From the main thread ----

    fun resize(width: Int, height: Int) = handler.post {
        this.width = width
        this.height = height
        schedule()
    }

    /** Whether it may draw at all: off while its view cannot be seen. */
    fun setRunning(on: Boolean) = handler.post {
        if (running == on) return@post
        running = on
        if (on) {
            lastDraw = 0L
            schedule()
        }
    }

    /** Something changed: draw again, if it had stopped. */
    fun wake() = handler.post { schedule() }

    /** Lets go of the surface before its owner takes it back, and ends the thread. Waits for both. */
    fun close() {
        val done = CountDownLatch(1)
        handler.post {
            runCatching { closeEgl() }
            done.countDown()
        }
        runCatching { done.await(700, TimeUnit.MILLISECONDS) }
        thread.quitSafely()
    }

    // ---- Frames ----

    private fun schedule() {
        if (!ready || !running || scheduled) return
        scheduled = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        scheduled = false
        if (!ready || !running) return
        // Sixty or so a second is plenty: on a faster screen, every other refresh.
        val period = frameTimeNanos - lastVsync
        lastVsync = frameTimeNanos
        if (period in 1 until FAST_REFRESH_NANOS && !skipped) {
            skipped = true
            schedule()
            return
        }
        skipped = false
        val dt = if (lastDraw == 0L) 0f else ((frameTimeNanos - lastDraw) / 1e9f).coerceIn(0f, 0.05f)
        lastDraw = frameTimeNanos
        try {
            draw(dt)
        } catch (error: Throwable) {
            fail(error)
            return
        }
        if (!shown) {
            shown = true
            main.post { events.onFirstFrame() }
        }
        if (frame.moving) schedule() else lastDraw = 0L
    }

    private fun draw(dt: Float) {
        val model = model ?: return
        if (width <= 0 || height <= 0) return
        scene.step(dt, width.toFloat() / height, model.scale, frame)

        GLES30.glViewport(0, 0, width, height)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glDepthMask(true)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUseProgram(program)

        GLES30.glUniformMatrix4fv(at("uViewProj"), 1, false, frame.viewProj, 0)
        GLES30.glUniform3fv(at("uEye"), 1, frame.eye, 0)
        GLES30.glUniform1i(at("uScreen"), 0)
        GLES30.glUniform3f(at("uFanCentre"), rotorAt[0], rotorAt[1], rotorAt[2])
        GLES30.glUniform3fv(at("uFanA"), 1, frame.fan, 0)
        GLES30.glUniform3fv(at("uFanB"), 1, frame.fan, 3)
        GLES30.glUniform3fv(at("uFanC"), 1, frame.fan, 6)
        GLES30.glUniform3fv(at("uFanD"), 1, frame.fan, 9)
        GLES30.glUniform1f(at("uFanLevel"), frame.fanLevel)
        GLES30.glUniform1f(at("uFanTurn"), frame.fanTurn)
        GLES30.glUniform1f(at("uFanComet"), frame.fanComet)
        GLES30.glUniform3fv(at("uLogoColor"), 1, frame.logo, 0)
        GLES30.glUniform1f(at("uLogoLevel"), frame.logoLevel)
        GLES30.glUniform3fv(at("uTriggerColor"), 1, frame.trigger, 0)
        GLES30.glUniform1f(at("uTriggerLevel"), frame.triggerLevel)
        GLES30.glUniform1f(at("uBlur"), frame.blur)
        GLES30.glUniform1f(at("uBlurTurn"), frame.blurTurn)

        var blending = false
        model.parts.forEachIndexed { index, part ->
            val material = part.material
            if (material.blend && !blending) {
                // Laid over what is drawn already, without hiding anything still to come.
                blending = true
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glDepthMask(false)
            }
            val move = model.nodes[part.node] ?: ORIGIN
            // The one part that slides is the Magic Key, as far along as the scene has it.
            val slide = model.slides[part.node] ?: ORIGIN
            Matrix.setIdentityM(local, 0)
            Matrix.translateM(
                local, 0, move[0] + slide[0] * frame.key, move[1] + slide[1] * frame.key, move[2] + slide[2] * frame.key,
            )
            if (part.node == PhoneModel.ROTOR) Matrix.rotateM(local, 0, frame.rotorDegrees, 0f, 0f, 1f)
            Matrix.multiplyMM(world, 0, frame.place, 0, local, 0)
            GLES30.glUniformMatrix4fv(at("uLocal"), 1, false, local, 0)
            GLES30.glUniformMatrix4fv(at("uModel"), 1, false, world, 0)
            GLES30.glUniform4fv(at("uBase"), 1, material.base, 0)
            GLES30.glUniform1f(at("uMetal"), material.metal)
            GLES30.glUniform1f(at("uRough"), material.rough)
            GLES30.glUniform1i(at("uKind"), material.kind)
            GLES30.glBindVertexArray(arrays[index])
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, part.indexCount, part.indexType, 0)
        }
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)

        if (!EGL14.eglSwapBuffers(display, eglSurface)) {
            error("eglSwapBuffers failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
        }
    }

    private fun at(name: String) = uniforms[name] ?: -1

    // ---- Setting up ----

    private fun text(asset: String) = assets.open(asset).bufferedReader().use { it.readText() }

    private fun link(vertex: String, fragment: String): Int {
        val id = GLES30.glCreateProgram()
        for ((type, source) in listOf(GLES30.GL_VERTEX_SHADER to vertex, GLES30.GL_FRAGMENT_SHADER to fragment)) {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val status = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) error("Shader did not compile: ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glAttachShader(id, shader)
            GLES30.glDeleteShader(shader)
        }
        GLES30.glLinkProgram(id)
        val status = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) error("Shaders did not link: ${GLES30.glGetProgramInfoLog(id)}")
        return id
    }

    /** One vertex array to a part: positions, normals and texture coordinates in slots 0 to 2. */
    private fun upload(model: PhoneModel) {
        arrays = IntArray(model.parts.size)
        GLES30.glGenVertexArrays(arrays.size, arrays, 0)
        model.parts.forEachIndexed { index, part ->
            GLES30.glBindVertexArray(arrays[index])
            val buffers = IntArray(4)
            GLES30.glGenBuffers(4, buffers, 0)
            listOf(part.positions to 3, part.normals to 3, part.uvs to 2).forEachIndexed { slot, (data, size) ->
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[slot])
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.capacity(), data, GLES30.GL_STATIC_DRAW)
                GLES30.glEnableVertexAttribArray(slot)
                GLES30.glVertexAttribPointer(slot, size, GLES30.GL_FLOAT, false, 0, 0)
            }
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, buffers[3])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, part.indices.capacity(), part.indices, GLES30.GL_STATIC_DRAW)
        }
        GLES30.glBindVertexArray(0)
    }

    /**
     * The picture on the phone's screen, with smaller copies of itself for when the phone is far
     * off. It is the only texture there is, and stays bound to the first unit.
     */
    private fun picture(asset: String) {
        val bitmap = assets.open(asset).use { BitmapFactory.decodeStream(it) } ?: error("$asset is not a picture")
        val id = IntArray(1)
        GLES30.glGenTextures(1, id, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0])
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        bitmap.recycle()
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    private fun openEgl(surface: SurfaceTexture) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL did not start" }
        // Smooth edges and a deep depth buffer where the phone offers them, and less where it
        // does not: a config can be listed and still be refused for this surface.
        for ((samples, depth) in listOf(4 to 24, 0 to 24, 4 to 16, 0 to 16)) {
            val config = config(samples, depth) ?: continue
            val context = EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
            )
            if (context == EGL14.EGL_NO_CONTEXT) continue
            val window = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (window != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, window, window, context)) {
                eglContext = context
                eglSurface = window
                return
            }
            if (window != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, window)
            EGL14.eglDestroyContext(display, context)
        }
        error("no OpenGL ES 3 surface: 0x${Integer.toHexString(EGL14.eglGetError())}")
    }

    private fun config(samples: Int, depth: Int): EGLConfig? {
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, depth,
            EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0,
            EGL14.EGL_SAMPLES, samples,
            EGL14.EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) || count[0] < 1) return null
        return found[0]
    }

    private fun closeEgl() {
        ready = false
        Choreographer.getInstance().removeFrameCallback(this)
        scheduled = false
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
        if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, eglContext)
        EGL14.eglReleaseThread()
        eglSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
    }

    private fun fail(error: Throwable) {
        runCatching { closeEgl() }
        main.post { events.onFailed(error) }
    }

    private companion object {
        /** A refresh shorter than this is a screen running faster than 105 Hz. */
        const val FAST_REFRESH_NANOS = 9_500_000L
        val ORIGIN = FloatArray(3)
        val UNIFORMS = listOf(
            "uViewProj", "uModel", "uLocal", "uEye", "uBase", "uMetal", "uRough", "uKind", "uScreen",
            "uFanCentre", "uFanA", "uFanB", "uFanC", "uFanD", "uFanLevel", "uFanTurn", "uFanComet",
            "uLogoColor", "uLogoLevel", "uTriggerColor", "uTriggerLevel", "uBlur", "uBlurTurn",
        )
    }
}
