package com.elitedarkkaiser.redmagic.ui

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLongArray

/**
 * Interface sound effects, with one switch in Settings to turn them all off and a choice of
 * [Preset] styles.
 *
 * The clips are synthesized by scripts/make_sounds.py into res/raw as sfx_<preset>_<sound>.wav.
 * Only the chosen preset is held in memory. They play from a SoundPool loaded off the main thread
 * so a tap sounds at once, with a minimum gap per sound so a burst of events does not stack into
 * noise, and a short sound that is cut off by whatever bigger sound follows it (a row that opens a
 * page plays the page sound, not both).
 *
 * The clips are looked up by name, so res/raw/keep.xml keeps them through resource shrinking.
 */
object UiSounds {

    enum class Sound(val key: String, val gapMs: Long, val short: Boolean = false) {
        /** Taps on rows, buttons, cards and choice chips. */
        CLICK("click", 60L, short = true),
        /** A slider passing a step. */
        TICK("tick", 45L, short = true),
        /** A switch turned on, by its own tap or drag or by tapping its row. */
        SWITCH_ON("switch_on", 80L, short = true),
        /** A switch turned off. Lower than [SWITCH_ON], so the two are told apart by ear. */
        SWITCH_OFF("switch_off", 80L, short = true),
        /** Moving between tabs, and closing a page. */
        TAB("tab", 160L),
        /** A page or dialog opening. */
        PAGE_OPEN("page_open", 160L),
        /** Something finished: copied to the clipboard, a setting applied. */
        SUCCESS("success", 160L),
        /** Something refused or failed. */
        ERROR("error", 300L);

        companion object {
            fun switch(on: Boolean) = if (on) SWITCH_ON else SWITCH_OFF
        }
    }

    /** A set of the eight sounds in one style. [key] names the files, so never change one. */
    enum class Preset(val key: String, val label: String) {
        CLASSIC("classic", "Classic"),
        SOFT("soft", "Soft"),
        GLASS("glass", "Glass"),
        WOOD("wood", "Wood"),
        BUBBLE("bubble", "Bubble"),
        RETRO("retro", "Retro"),
        SCIFI("scifi", "Sci-fi"),
        MECHANICAL("mechanical", "Mechanical");

        companion object {
            /** The style saved under [key]. Bubble where none has been chosen. */
            fun of(key: String?) = entries.firstOrNull { it.key == key } ?: BUBBLE
        }
    }

    private const val PREFS = "sounds"
    private const val KEY_ENABLED = "ui_sounds_enabled"
    private const val KEY_PRESET = "ui_sounds_preset"
    private const val DEFAULT_ENABLED = true

    /** Below full so the clips sit under media rather than over it; the media volume scales this. */
    private const val GAIN = 0.8f

    private val loader = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ui-sfx-loader").apply { isDaemon = true }
    }
    private val player = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ui-sfx-player").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }
    }

    private val lastAt = AtomicLongArray(Sound.entries.size)
    private val loaded = ConcurrentHashMap.newKeySet<Int>()

    /** The loaded preset's sample per sound. Replaced whole when the preset changes. */
    @Volatile private var samples: Map<Sound, Int> = emptyMap()
    @Volatile private var pool: SoundPool? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var enabledCache: Boolean? = null
    @Volatile private var presetCache: Preset? = null
    /** A sample to play as soon as it finishes loading: the preview of a newly chosen preset. */
    @Volatile private var previewSample = 0

    /** Only touched on [player]'s thread. */
    private var clickStream = 0

    /** Loads the chosen preset in the background, once. Safe to call again. */
    fun init(context: Context) {
        synchronized(this) {
            if (appContext != null) return
            appContext = context.applicationContext
        }
        val app = context.applicationContext
        enabled(app)
        val chosen = preset(app)
        loader.execute {
            runCatching {
                // The media stream rather than sonification: screen recorders capture media, and
                // the clips then follow the media volume like any other app sound.
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val sp = SoundPool.Builder()
                    .setMaxStreams(4)
                    .setAudioAttributes(attrs)
                    .build()
                sp.setOnLoadCompleteListener { _, sampleId, status ->
                    if (status != 0) return@setOnLoadCompleteListener
                    loaded += sampleId
                    if (sampleId == previewSample) {
                        previewSample = 0
                        if (enabledCache != false) player.execute { runCatching { start(sp, Sound.SUCCESS, sampleId) } }
                    }
                }
                pool = sp
                load(app, sp, chosen, preview = false)
            }
        }
    }

    fun enabled(context: Context): Boolean =
        enabledCache ?: context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, DEFAULT_ENABLED)
            .also { enabledCache = it }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        enabledCache = enabled
    }

    fun preset(context: Context): Preset =
        presetCache ?: Preset.of(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PRESET, null)
        ).also { presetCache = it }

    /**
     * Switches to [preset] and, when [preview] is set and sounds are on, plays its success sound
     * once it has loaded, so the choice is heard at once.
     */
    fun setPreset(context: Context, preset: Preset, preview: Boolean = true) {
        val app = context.applicationContext
        if (preset == preset(app)) {
            if (preview) play(app, Sound.SUCCESS)
            return
        }
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_PRESET, preset.key).apply()
        presetCache = preset
        loader.execute {
            runCatching {
                val sp = pool ?: return@runCatching
                // A newer choice is already queued behind this one: leave the work to it.
                if (presetCache != preset) return@runCatching
                load(app, sp, preset, preview)
            }
        }
    }

    /** Runs on [loader]. Drops the old preset's samples and loads [preset]'s. */
    private fun load(app: Context, sp: SoundPool, preset: Preset, preview: Boolean) {
        val old = samples
        samples = emptyMap()
        old.values.forEach { id ->
            loaded -= id
            runCatching { sp.unload(id) }
        }
        val next = HashMap<Sound, Int>()
        for (sound in Sound.entries) {
            val res = rawId(app, "sfx_${preset.key}_${sound.key}")
            if (res == 0) continue
            next[sound] = sp.load(app, res, 1)
        }
        if (preview) previewSample = next[Sound.SUCCESS] ?: 0
        samples = next
    }

    // Looked up by name since the preset is chosen at run time; keep.xml keeps the files.
    @SuppressLint("DiscouragedApi")
    private fun rawId(app: Context, name: String): Int =
        app.resources.getIdentifier(name, "raw", app.packageName)

    /**
     * Plays [sound] unless sounds are switched off or it played too recently. [context] is only
     * read for the setting, so any context will do. Never throws and never blocks the caller.
     */
    fun play(context: Context, sound: Sound) {
        if (!enabled(context)) return
        val sp = pool ?: return
        val sample = samples[sound] ?: return
        if (sample !in loaded) return

        val now = SystemClock.elapsedRealtime()
        val idx = sound.ordinal
        val prev = lastAt.get(idx)
        if (now - prev < sound.gapMs) return
        if (!lastAt.compareAndSet(idx, prev, now)) return

        player.execute { runCatching { start(sp, sound, sample) } }
    }

    /** Runs on [player]. */
    private fun start(sp: SoundPool, sound: Sound, sample: Int) {
        if (sound.short) {
            // One short sound at a time: a fresh tap restarts it rather than layering.
            if (clickStream != 0) sp.stop(clickStream)
            clickStream = sp.play(sample, GAIN, GAIN, 1, 0, 1f)
        } else {
            // The bigger sound of the same action wins over its click.
            if (clickStream != 0) {
                sp.stop(clickStream)
                clickStream = 0
            }
            sp.play(sample, GAIN, GAIN, 2, 0, 1f)
        }
    }

    /**
     * Wraps a slider's value callback so it ticks, heard and felt, each time the thumb crosses a
     * step: the slider's own steps when it has them, else one of [buckets] even divisions of its
     * range. [view] is the slider's own view, for the vibration.
     */
    class SliderTicker(
        private val context: Context,
        private val buckets: Int = 20,
        private val view: () -> android.view.View?
    ) {
        private var last: Int? = null

        fun onValue(value: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0) {
            val span = range.endInclusive - range.start
            if (span <= 0f) return
            val divisions = if (steps > 0) steps + 1 else buckets
            val position = Math.round((value - range.start) / span * divisions)
            val previous = last
            last = position
            if (previous != null && previous != position) {
                play(context, Sound.TICK)
                UiHaptics.perform(view(), UiHaptics.Kind.TICK)
            }
        }

        /** Call when the drag ends, so the next drag's first value does not count as a step. */
        fun reset() { last = null }
    }
}
