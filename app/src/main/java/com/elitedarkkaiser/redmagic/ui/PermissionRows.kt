package com.elitedarkkaiser.redmagic.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.elitedarkkaiser.redmagic.CallLightingPermission
import com.elitedarkkaiser.redmagic.DeviceScanActions
import com.elitedarkkaiser.redmagic.NotificationAccess
import com.elitedarkkaiser.redmagic.PermissionActions
import com.elitedarkkaiser.redmagic.RootShell
import com.elitedarkkaiser.redmagic.gametrigger.TriggerSetup
import com.elitedarkkaiser.redmagic.hasCachedRootAccessStorage
import com.elitedarkkaiser.redmagic.setCachedRootAccessStorage

/**
 * Everything the app can be given: what each is for, whether it has it, and a way to get it.
 * Settings shows them as a list of rows, for looking again later, and the first-run guide as
 * cards that are tapped.
 *
 * Nothing here is new to the app. Each feature already asks for what it needs when it is first
 * used, and this asks in the same way, with root where the app has it and through Android's own
 * screen where it does not. What it adds is one place that shows all of it.
 */
internal object PermissionRows {

    /** One thing the app can be given. */
    private class Item(
        val title: String,
        val reason: String,
        val glyph: String,
        val shape: CardShape,
        val tertiary: Boolean = false,
        /** How much it matters, in a word, for a card to say beside its title. */
        val badge: String = "Optional",
        /** Cheap, and asked on the main thread about once a second while the list is showing. */
        val granted: (Context) -> Boolean,
        /** Sets about getting it. [done] is called on the main thread when there is an answer. */
        val grant: (Activity, done: () -> Unit) -> Unit
    )

    private class Row(val item: Item, val icon: ShapeIcon, val button: Button, val tick: View) {
        private var shown: Boolean? = null

        /** Shows where things stand. True if that is not what the row showed before. */
        fun refresh(context: Context, animate: Boolean): Boolean {
            val now = runCatching { item.granted(context) }.getOrDefault(false)
            if (now == shown) return false
            val first = shown == null
            shown = now
            icon.setOn(now, animate && !first)
            button.visibility = if (now) View.GONE else View.VISIBLE
            tick.visibility = if (now) View.VISIBLE else View.GONE
            if (now && animate && !first && !GuideMotion.still(context)) {
                tick.scaleX = 0.2f
                tick.scaleY = 0.2f
                tick.animate().scaleX(1f).scaleY(1f)
                    .setDuration(M3.Motion.medium4)
                    .setInterpolator(android.view.animation.OvershootInterpolator(2.4f))
                    .start()
            }
            return !first
        }
    }

    private val main = Handler(Looper.getMainLooper())

    private fun open(activity: Activity, intent: Intent) {
        runCatching { activity.startActivity(intent) }.onFailure {
            UiToast.error(activity, "Couldn't open that settings screen")
        }
    }

    /** Whether Android has been told to leave the app alone: it is off battery optimisation. */
    private fun unrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true

    private val root = Item(
        title = "Root access",
        reason = "Used for every hardware control.",
        glyph = Icons.ROOT,
        shape = CardShape.SOFT_BURST,
        badge = "Required",
        // The last answer the app had, not a fresh one: asking again is a root shell, and what
        // that costs is a prompt in front of the user. The button is what asks.
        granted = { hasCachedRootAccessStorage(it) },
        grant = { activity, done ->
            val app = activity.applicationContext
            Thread({
                val granted = RootShell.hasRoot()
                setCachedRootAccessStorage(app, granted)
                // Which phone this is, is read through root as well. Started now so that it is
                // known by the time the guide has been finished.
                if (granted) DeviceScanActions.runBackgroundScan(app)
                main.post {
                    if (!granted) {
                        UiToast.error(activity,
                            "Root was denied. Allow Redmagic Control Center in your root manager.")
                    }
                    done()
                }
            }, "guide-root").start()
        }
    )

    private val notifications = Item(
        title = "Notifications",
        reason = "Shows quick controls and running services.",
        glyph = Icons.NOTIFICATION,
        shape = CardShape.COOKIE_9,
        badge = "Recommended",
        granted = { NotificationAccess.allowed(it) },
        grant = { activity, done ->
            val host = activity as? NotificationAccess.Host
            if (host == null) {
                NotificationAccess.openSettings(activity)
                done()
            } else {
                val asked = SystemClock.uptimeMillis()
                host.requestNotifications { allowed ->
                    // An answer that fast was not the user's: Android stops showing its question
                    // once it has been refused, and answers no on its own. Its settings screen
                    // is then the only place left to say yes.
                    if (!allowed && SystemClock.uptimeMillis() - asked < 450L) {
                        NotificationAccess.openSettings(activity)
                    }
                    done()
                }
            }
        }
    )

    private val background = Item(
        title = "Background",
        reason = "Keeps Android from stopping the app's services.",
        glyph = Icons.BATTERY,
        shape = CardShape.COOKIE_4,
        badge = "Recommended",
        granted = { unrestricted(it) },
        grant = { activity, done ->
            val app = activity.applicationContext
            Thread({
                // With root the app is put on the battery allowlist directly, and a restriction
                // set by hand is lifted with it. Without root, Android asks the user.
                val user = Process.myUid() / 100_000
                val viaRoot = hasCachedRootAccessStorage(app) && run {
                    RootShell.exec(
                        "dumpsys deviceidle whitelist +${app.packageName}; " +
                            "cmd appops set --user $user ${app.packageName} RUN_ANY_IN_BACKGROUND allow"
                    )
                    // Judged by whether it is on the list now, not by what the shell said.
                    unrestricted(app)
                }
                main.post {
                    if (!viaRoot) {
                        val ask = Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${activity.packageName}")
                        )
                        // A ROM without Android's question still has the list it adds to.
                        runCatching { activity.startActivity(ask) }.onFailure {
                            open(activity, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }
                    done()
                }
            }, "guide-background").start()
        }
    )

    private val usage = Item(
        title = "Usage access",
        reason = "Lets Game Mode see which app is open.",
        glyph = Icons.USAGE,
        shape = CardShape.PENTAGON,
        tertiary = true,
        granted = { PermissionActions.hasUsageStatsPermission(it) },
        grant = { activity, done ->
            val app = activity.applicationContext
            Thread({
                val user = Process.myUid() / 100_000
                val viaRoot = hasCachedRootAccessStorage(app) &&
                    RootShell.exec("cmd appops set --user $user ${app.packageName} GET_USAGE_STATS allow") &&
                    PermissionActions.hasUsageStatsPermission(app)
                main.post {
                    if (!viaRoot) open(activity, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    done()
                }
            }, "guide-usage").start()
        }
    )

    private val triggers = Item(
        title = "Trigger mapping",
        reason = "Overlay and accessibility access, for trigger taps in games.",
        glyph = Icons.TRIGGERS,
        shape = CardShape.CLOVER,
        granted = { TriggerSetup.state(it).ready },
        grant = { activity, done ->
            // Android's own screen for whichever of the two is still missing.
            fun openMissing(state: TriggerSetup.State) = open(activity,
                if (!state.overlay) {
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${activity.packageName}"))
                } else {
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                }
            )
            if (!hasCachedRootAccessStorage(activity)) {
                // Without root there is nothing to try first, and trying would put the root
                // manager's question in front of someone who asked for something else.
                openMissing(TriggerSetup.state(activity))
                done()
            } else {
                TriggerSetup.ensure(activity) { result ->
                    if (!result.state.ready && !activity.isDestroyed) {
                        UiToast.info(activity, result.message, long = true)
                        openMissing(result.state)
                    }
                    done()
                }
            }
        }
    )

    private val calls = Item(
        title = "Phone state",
        reason = "Lets call lighting react to calls.",
        glyph = Icons.CALLS,
        shape = CardShape.FLOWER,
        tertiary = true,
        granted = { CallLightingPermission.granted(it) },
        grant = { activity, done ->
            val host = activity as? CallLightingPermission.Host
            if (host == null) done() else host.requestPhoneState { done() }
        }
    )

    /** In the order shown, under the heading each belongs to. */
    private val sections: List<Pair<String, List<Item>>> = listOf(
        "Required" to listOf(root),
        "Recommended" to listOf(notifications, background),
        "Optional" to listOf(usage, triggers, calls)
    )

    /** Whether root was granted the last time the app asked. */
    fun rootGranted(context: Context): Boolean = hasCachedRootAccessStorage(context)

    /** How many of them the app has, for a card to say. */
    fun summary(context: Context): String {
        val all = sections.flatMap { it.second }
        val have = all.count { runCatching { it.granted(context) }.getOrDefault(false) }
        return "$have of ${all.size} granted"
    }

    /**
     * The list. [onChanged] is told whenever one of them is granted or taken away, including from
     * Android's own screens while the list is still showing.
     */
    fun build(activity: Activity, m3: M3, onChanged: () -> Unit = {}): LinearLayout {
        val rows = mutableListOf<Row>()
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

        fun refresh(animate: Boolean) {
            var changed = false
            for (row in rows) if (row.refresh(activity, animate)) changed = true
            if (changed) onChanged()
        }

        for ((heading, items) in sections) {
            list.addView(m3.groupHeader(heading))
            for (item in items) {
                val icon = ShapeIcon(activity, item.glyph, item.shape, item.tertiary)
                val tick = TextView(activity).apply {
                    text = Icons.CHECK
                    gravity = Gravity.CENTER
                    m3.styleGlyph(this, 18f, m3.primary)
                    contentDescription = "Granted"
                    visibility = View.GONE
                }
                lateinit var button: Button
                button = m3.button("Grant", M3.ButtonKind.Tonal) {
                    // One at a time: a second root prompt on top of the first helps nobody.
                    button.isEnabled = false
                    button.alpha = M3.Metrics.disabledAlpha
                    item.grant(activity) {
                        button.isEnabled = true
                        button.alpha = 1f
                        if (!activity.isDestroyed) refresh(animate = true)
                    }
                }
                val trailing = FrameLayout(activity).apply {
                    addView(button, FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
                    ))
                    addView(tick, FrameLayout.LayoutParams(
                        m3.dp(M3.Metrics.touchTarget), m3.dp(M3.Metrics.touchTarget), Gravity.CENTER
                    ))
                }
                val view = m3.row(title = item.title, supporting = item.reason, trailing = trailing)
                view.addView(icon, 0, LinearLayout.LayoutParams(m3.dp(44), m3.dp(44)).apply {
                    marginEnd = m3.dp(M3.Metrics.listInset)
                })
                list.addView(view)
                rows += Row(item, icon, button, tick)
            }
        }
        m3.connectRows(list)
        refresh(animate = false)

        // Most of these are given in Android's own screens, which say nothing to this one when
        // the user comes back from them. So it looks, for as long as it is on screen.
        val look = object : Runnable {
            override fun run() {
                refresh(animate = true)
                list.postDelayed(this, 1000L)
            }
        }
        list.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { list.postDelayed(look, 1000L) }
            override fun onViewDetachedFromWindow(v: View) { list.removeCallbacks(look) }
        })
        return list
    }

    /**
     * The same things as cards, for the first-run guide. There is no button on one: the card is
     * what is tapped, and it changes its look when what it asked for has been given. [onChanged]
     * is told whenever one of them is granted or taken away, as it is by [build].
     */
    fun cards(activity: Activity, m3: M3, onChanged: () -> Unit = {}): LinearLayout {
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val cards = mutableListOf<Pair<Item, GuideCard>>()
        val shown = HashMap<Item, Boolean>()

        fun refresh(animate: Boolean) {
            var changed = false
            for ((item, card) in cards) {
                val now = runCatching { item.granted(activity) }.getOrDefault(false)
                val before = shown[item]
                if (now == before) continue
                shown[item] = now
                card.setOn(now, animate && before != null)
                if (before == null) continue
                changed = true
                // Given, wherever that was done: here, or in one of Android's screens just left.
                if (now && animate) {
                    UiSounds.play(activity, UiSounds.Sound.SWITCH_ON)
                    UiHaptics.perform(card, UiHaptics.Kind.TOGGLE_ON)
                }
            }
            if (changed) onChanged()
        }

        for (item in sections.flatMap { it.second }) {
            val card = GuideCard(
                activity, m3, item.title, item.reason, item.glyph, item.shape, item.tertiary, item.badge
            )
            card.states = "Granted" to "Not granted"
            card.setOnClickListener {
                if (shown[item] == true) {
                    // Nothing left to ask for. Felt, so the tap is not taken for a miss.
                    UiHaptics.perform(card, UiHaptics.Kind.TICK)
                    return@setOnClickListener
                }
                UiSounds.play(activity, UiSounds.Sound.CLICK)
                UiHaptics.perform(card, UiHaptics.Kind.TAP)
                // One at a time: a second root prompt on top of the first helps nobody.
                card.setBusy(true)
                item.grant(activity) {
                    card.setBusy(false)
                    if (!activity.isDestroyed) refresh(animate = true)
                }
            }
            list.addView(card, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = m3.dp(M3.Space.xs) })
            cards += item to card
        }
        refresh(animate = false)

        // As for the rows: Android's own screens say nothing on the way back from them.
        val look = object : Runnable {
            override fun run() {
                refresh(animate = true)
                list.postDelayed(this, 1000L)
            }
        }
        list.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { list.postDelayed(look, 1000L) }
            override fun onViewDetachedFromWindow(v: View) { list.removeCallbacks(look) }
        })
        return list
    }
}
