package com.elitedarkkaiser.redmagic.ui

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.elitedarkkaiser.redmagic.OtaUpdates
import com.elitedarkkaiser.redmagic.xposed.GameAssistSettings
import com.elitedarkkaiser.redmagic.xposed.ModuleStatus
import com.elitedarkkaiser.redmagic.xposed.SoftwareControlsSettings
import com.elitedarkkaiser.redmagic.xposed.WindowModSettings
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Software: everything this app changes about other software. The look of the phone, the Xposed
 * module's tweaks, then upkeep. The module's cards grey out until the module has loaded.
 */
object SoftwareTabUi {
    private const val BLOCK_UPDATES = "Block system updates"

    /** Where each card sits and how it looks. */
    internal fun decorate(activity: Activity, item: IconifyGrid.Item): IconifyGrid.Item = when (item.title) {
        "System theme" -> item.copy(group = "Look", order = 0, wide = true, shape = CardShape.FLOWER)
        "Display density" -> item.copy(group = "Look", order = 1, wide = true, shape = CardShape.COOKIE_9,
            status = { "${activity.resources.configuration.densityDpi} dpi" })
        "Floating windows" -> item.copy(group = "Xposed module", order = 10, shape = CardShape.PENTAGON)
        "Icon pack" -> item.copy(group = "Xposed module", order = 11, shape = CardShape.COOKIE_12)
        "GameAssist" -> item.copy(group = "Xposed module", order = 12, shape = CardShape.SOFT_BURST)
        "Volume Step Control" -> item.copy(group = "Xposed module", order = 13, shape = CardShape.CLOVER)
        "Launcher recents" -> item.copy(group = "Xposed module", order = 14, wide = true, shape = CardShape.COOKIE_4)
        "Optimization" -> item.copy(group = "Maintenance", order = 20, wide = true,
            shape = CardShape.SOFT_BURST, tertiary = true, extra = { perfExtra(it) })
        BLOCK_UPDATES -> item.copy(group = "Maintenance", order = 21, wide = true,
            shape = CardShape.PILL, tertiary = true)
        else -> item.copy(group = "More", order = 90, shape = CardShape.PENTAGON, tertiary = true)
    }

    data class Result(val view: LinearLayout)

    fun create(deps: SoftwareTabDeps): Result {
        val container = deps.scrollTabContainer()
        val context = container.context
        val activity = deps.activity()
        val m3 = M3(context)

        val onStatus = mutableListOf<(Map<String, String>?) -> Unit>()

        val fixes = XposedTabUi.fixesCard(context, m3)
        val limit = XposedTabUi.limitCard(context, m3, onStatus)

        // The master switch hides the rest rather than disabling it in place, and the hooks stand
        // down on the same flag, so what is on screen and what the ROM is doing stay in step.
        fun applyWindowMaster(on: Boolean) {
            val visibility = if (on) View.VISIBLE else View.GONE
            fixes.visibility = visibility
            limit.visibility = visibility
        }

        // What only works with the Xposed module loaded. Each opens as a page of its own.
        val windowsPage = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(XposedTabUi.masterCard(context, m3) { on ->
                WindowModSettings.setEnabled(context, on)
                applyWindowMaster(on)
                XposedTabUi.push(context)
            })
            addView(fixes)
            addView(limit)
        }
        val iconPackPage = XposedTabUi.iconPackCard(context, m3, activity)
        val gameAssistPage = XposedTabUi.gameAssistCard(context, m3)
        val volumePage = SoftwareControlsUi.volumePage(activity, m3)
        val launcherPage = SoftwareControlsUi.launcherPage(activity, m3)
        val modulePages = listOf(windowsPage, iconPackPage, gameAssistPage)
        val softwareControlsPages = listOf(volumePage, launcherPage)
        (modulePages + softwareControlsPages).forEach {
            m3.connectRows(it)
            m3.tintWidgets(it)
        }
        // Found now, while they are still on their pages: SectionPages.item moves each one onto
        // its card, out of the trees the module gate below disables.
        val moduleMasters = modulePages.mapNotNull { M3.MasterSwitch.find(it) }
        val softwareControlsMasters = softwareControlsPages.mapNotNull { M3.MasterSwitch.find(it) }
        applyWindowMaster(WindowModSettings.getEnabled(context))

        // Root and the package manager, not a hook. Whether this phone has an updater to block is
        // a root read, so the card is dropped from the grid once that comes back empty.
        lateinit var grid: LinearLayout
        val items = mutableListOf<IconifyGrid.Item>()
        val blockUpdatesRow = rootSwitchRow(
            context, m3,
            title = BLOCK_UPDATES,
            supporting = "Turns off ZTE's updater. An update would remove root.",
            glyph = Icons.SHIELD,
            available = { OtaUpdates.present(context).isNotEmpty() },
            read = { OtaUpdates.blocked(context) },
            write = { on -> OtaUpdates.setBlocked(context, on) },
            refusedMessage = "Couldn't change the updater",
            onAvailability = { usable ->
                if (!usable) items.removeAll { it.title == BLOCK_UPDATES }
                IconifyGrid.fill(grid, items)
            }
        )
        val blockUpdatesPage = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(blockUpdatesRow)
        }
        m3.connectRows(blockUpdatesPage)
        m3.tintWidgets(blockUpdatesPage)

        items += listOf(
            IconifyGrid.Item("System theme", "Recolour the whole phone",
                Icons.COLOR_PALETTE, SystemThemeUi.master(activity)) { SystemThemeUi.show(activity) },
            SectionPages.item(activity, SectionPages.entry(DisplayDensityUi.card(activity))),
            SectionPages.item(activity, SectionPages.Entry(
                "Floating windows", "Fixes and a limit for small windows", Icons.WINDOW, windowsPage)),
            SectionPages.item(activity, SectionPages.Entry(
                "Icon pack", "One icon pack everywhere", Icons.ICON_PACK_MASTER, iconPackPage)),
            SectionPages.item(activity, SectionPages.Entry(
                "GameAssist", "Tweaks for RedMagic's game space", Icons.GAME_ASSIST, gameAssistPage)),
            SectionPages.item(activity, SectionPages.Entry(
                "Volume Step Control", "Volume steps per button press", Icons.SOUND_MODE, volumePage)),
            SectionPages.item(activity, SectionPages.Entry(
                "Launcher recents", "Hide a launcher's home card in recents", Icons.HOME, launcherPage)),
            IconifyGrid.Item("Optimization", "Cache Cleaner and GMS Optimizer", Icons.PERF) {
                PerfTweaksUi.show(activity)
            },
            SectionPages.item(activity, SectionPages.Entry(
                BLOCK_UPDATES, "Keep ZTE's updater from removing root", Icons.SHIELD, blockUpdatesPage))
        ).map { decorate(activity, it) }
        grid = IconifyGrid.build(context, items)
        container.addView(grid)

        // One root shell for the whole tab, off the main thread. The same pass writes both settings
        // files out, so they exist for the next boot even if no control is touched.
        Thread {
            val module = ModuleStatus.read()
            container.post {
                // Greyed and untappable. Home's status card says why.
                modulePages.forEach { view ->
                    setTreeEnabled(view, module.healthy)
                    view.alpha = if (module.healthy) 1f else M3.Metrics.disabledAlpha
                }
                moduleMasters.forEach { setTreeEnabled(it, module.healthy) }
                // These hooks do not depend on the ROM's floating-window hook signatures.
                softwareControlsPages.forEach { view ->
                    setTreeEnabled(view, module.loaded)
                    view.alpha = if (module.loaded) 1f else M3.Metrics.disabledAlpha
                }
                softwareControlsMasters.forEach { setTreeEnabled(it, module.loaded) }
            }

            WindowModSettings.pushToDevice(context)
            GameAssistSettings.pushToDevice(context)
            SoftwareControlsSettings.pushVolume(context)
            SoftwareControlsSettings.pushLauncher(context)
            // Tidies up after the policy_control build. No-op once the key is gone.
            com.elitedarkkaiser.redmagic.StatusBarHide.clearLegacySetting()
            val status = WindowModSettings.readModuleStatus()
            container.post { onStatus.forEach { it(status) } }
        }.start()

        m3.connectRows(container)
        m3.tintWidgets(container)
        return Result(view = container)
    }

    /** Cache Cleaner and GMS Optimizer as two tiles, each with its own line. */
    private fun perfExtra(context: Context): View {
        val m3 = M3(context)
        val cleaner = CardExtras.tile(context, "Cache Cleaner", "Clears app caches")
        val gms = CardExtras.tile(context, "GMS Optimizer", "")
        return object : LinearLayout(context), LiveExtra {
            override fun refresh() {
                val on = com.elitedarkkaiser.redmagic.PerfTweaksPrefs.getBoolean(
                    context, com.elitedarkkaiser.redmagic.PerfTweaksPrefs.KEY_GMS_OPTIMIZER)
                CardExtras.setTileLine(gms, if (on) "On" else "Off")
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cleaner, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(gms, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = m3.dp(6) })
            refresh()
        }
    }

    /**
     * Switches every control under [view] on or off, and stops taps reaching them. A disabled
     * ViewGroup still hands touches to its children, so each child is switched as well.
     */
    private fun setTreeEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            view.isClickable = view.isClickable && enabled
            for (i in 0 until view.childCount) setTreeEnabled(view.getChildAt(i), enabled)
        }
    }

    /**
     * A switch whose state lives on the phone rather than in this app's preferences: read what the
     * phone has, write over root, then read back, because `pm` and `settings` can both refuse.
     * [read] and [write] block and are only called off the main thread.
     */
    private fun rootSwitchRow(
        context: Context,
        m3: M3,
        title: String,
        supporting: String,
        glyph: String,
        supportingView: TextView? = null,
        /** False hides the row: a switch that cannot work is worse than no switch. */
        available: () -> Boolean = { true },
        read: () -> Boolean,
        write: (Boolean) -> Unit,
        refusedMessage: String,
        /** Told what [available] answered, on the main thread. */
        onAvailability: (Boolean) -> Unit = {}
    ): LinearLayout {
        // The looper, not row.post: a row on a page is not attached until the page opens, and
        // View.post would hold the availability read until then.
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        // This row is the whole feature, so its switch is the feature's master and goes on the card.
        val switch = M3.MasterSwitch.mark(MaterialSwitch(context)) as MaterialSwitch
        val row = m3.row(
            title = title,
            supporting = supporting,
            supportingView = supportingView,
            glyph = glyph,
            trailing = switch
        )

        lateinit var bind: (Boolean) -> Unit
        // Assigning isChecked fires the listener as a finger does, so it comes off first.
        bind = { checked ->
            switch.setOnCheckedChangeListener(null)
            switch.isChecked = checked
            switch.setOnCheckedChangeListener { _, wanted ->
                com.elitedarkkaiser.redmagic.FreshInstallDefaults.keepUserChoice(context, "block_updates")
                switch.isEnabled = false
                Thread {
                    write(wanted)
                    val landed = read()
                    handler.post {
                        switch.isEnabled = true
                        if (landed != wanted) {
                            bind(landed)
                            UiToast.error(context, refusedMessage)
                        }
                    }
                }.start()
            }
        }

        Thread {
            val usable = available()
            val state = if (usable) read() else false
            handler.post {
                if (!usable) row.visibility = View.GONE else bind(state)
                onAvailability(usable)
            }
        }.start()

        return row
    }
}
