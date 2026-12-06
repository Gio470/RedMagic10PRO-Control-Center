package com.elitedarkkaiser.redmagic.ui.phone3d

import android.content.Context
import com.elitedarkkaiser.redmagic.FanLedCycle
import com.elitedarkkaiser.redmagic.savedFanLedStateStorage
import com.elitedarkkaiser.redmagic.savedLogoLedStateStorage
import com.elitedarkkaiser.redmagic.savedShoulderLedStateStorage
import com.elitedarkkaiser.redmagic.state.LedState
import java.util.concurrent.CopyOnWriteArraySet

/**
 * What the phone's fan and lights were last told to do, and where its Magic Key is, for the 3D
 * model to show.
 *
 * HardwareController notes every write that reaches the hardware here, whichever feature asked for
 * it, and the status poll adds what it reads back from the fan. Until either has spoken for a
 * light, [seed] fills it in from what was last saved. MagicKeyService says where the key is while
 * it is listening to it.
 */
internal object PhoneLive {
    @Volatile var fanOn = false
        private set
    @Volatile var fanLevel = 0
        private set

    /** As last read, or null since the fan was last written to: a reading from before is stale. */
    @Volatile var rpm: Int? = null
        private set
    @Volatile var fanLed = LedState()
        private set
    @Volatile var logoLed = LedState()
        private set

    /** The shoulder triggers' lights. */
    @Volatile var shoulderLed = LedState()
        private set

    /** Whether the Magic Key is pushed towards the cameras. Null until it has been read. */
    @Volatile var magicKeyUp: Boolean? = null
        private set

    /** When the fan was last written to, by [System.nanoTime]. */
    @Volatile private var fanWrittenAt = 0L
    private var fanLedKnown = false
    private var logoLedKnown = false
    private var shoulderLedKnown = false
    private val watchers = CopyOnWriteArraySet<Runnable>()

    /** [watcher] runs, on whatever thread made the change, each time something here changes. */
    fun watch(watcher: Runnable) { watchers += watcher }
    fun unwatch(watcher: Runnable) { watchers -= watcher }

    @Synchronized
    fun seed(context: Context) {
        if (!fanLedKnown) {
            // A rotation is shown one written colour at a time, so the fan on screen changes only
            // when the real one does. Until its first step is written, that is where it starts.
            val saved = savedFanLedStateStorage(context)
            fanLed = if (saved.color != FanLedCycle.CYCLE_COLOR) saved
            else saved.copy(color = FanLedCycle.colors(context).first())
            fanLedKnown = true
        }
        if (!logoLedKnown) { logoLed = savedLogoLedStateStorage(context); logoLedKnown = true }
        if (!shoulderLedKnown) { shoulderLed = savedShoulderLedStateStorage(context); shoulderLedKnown = true }
    }

    /** The fan's level was written; 0 switches it off. */
    fun fanSet(level: Int) {
        fanLevel = level
        fanOn = level > 0
        rpm = null
        fanWrittenAt = System.nanoTime()
        changed()
    }

    /** The fan was switched without its level being touched. */
    fun fanSwitched(on: Boolean) {
        fanOn = on
        rpm = null
        fanWrittenAt = System.nanoTime()
        changed()
    }

    /**
     * What the status poll read. A reading that lands just after a write was most likely taken
     * before it, and would turn the fan back to what it was until the next one.
     */
    fun fanRead(on: Boolean, level: Int, rpm: Int?) {
        if (fanWrittenAt != 0L && System.nanoTime() - fanWrittenAt < STALE_READ_NANOS) return
        if (on == fanOn && level == fanLevel && rpm == this.rpm) return
        fanOn = on
        fanLevel = level
        this.rpm = rpm
        changed()
    }

    @Synchronized
    fun fanLedSet(state: LedState) {
        fanLedKnown = true
        if (state == fanLed) return
        fanLed = state
        changed()
    }

    @Synchronized
    fun fanLedOff() = fanLedSet(fanLed.copy(enabled = false))

    @Synchronized
    fun logoLedSet(state: LedState) {
        logoLedKnown = true
        if (state == logoLed) return
        logoLed = state
        changed()
    }

    @Synchronized
    fun logoLedOff() = logoLedSet(logoLed.copy(enabled = false))

    @Synchronized
    fun shoulderLedSet(state: LedState) {
        shoulderLedKnown = true
        if (state == shoulderLed) return
        shoulderLed = state
        changed()
    }

    @Synchronized
    fun shoulderLedOff() = shoulderLedSet(shoulderLed.copy(enabled = false))

    fun magicKeySet(up: Boolean) {
        if (magicKeyUp == up) return
        magicKeyUp = up
        changed()
    }

    private fun changed() = watchers.forEach { it.run() }

    private const val STALE_READ_NANOS = 1_500_000_000L
}
