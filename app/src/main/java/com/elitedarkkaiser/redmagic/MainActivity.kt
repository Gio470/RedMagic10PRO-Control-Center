package com.elitedarkkaiser.redmagic

import androidx.activity.ComponentActivity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.color.MaterialColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.foundation.background
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.elitedarkkaiser.redmagic.state.LedState
import com.elitedarkkaiser.redmagic.ui.M3
import com.elitedarkkaiser.redmagic.ui.glassbar.GlassBarScaffold
import com.elitedarkkaiser.redmagic.ui.glassbar.GlassBottomBarColors
import com.elitedarkkaiser.redmagic.ui.glassbar.GlassBottomBarTab

class MainActivity : ComponentActivity(), NotificationAccess.Host, CallLightingPermission.Host {

    private var useFahrenheit = true
    private var fanPowerEnabled = false
    private var statusRefreshIntervalMs = RefreshIntervals.DEFAULT_STATUS_MS

    private lateinit var curveStatusText: TextView
    private lateinit var fanSeek: com.elitedarkkaiser.redmagic.ui.ComposeSlider
    private lateinit var autoCurveCheck: android.widget.CompoundButton
    private lateinit var fanPowerSwitch: android.widget.CompoundButton
    // Move the two Cooling switches without re-running what a tap on them does -- see
    // CoolingTabUi.Refs.setFanPowerChecked.
    private var setFanPowerChecked: (Boolean) -> Unit = {}
    private var setAutoCurveChecked: (Boolean) -> Unit = {}
    private var syncFanLevel: (Int) -> Unit = {}
    private var refreshCurveSelection: (String) -> Unit = {}
    private var setCurveControlsEnabled: (Boolean) -> Unit = {}
    private var applyFanEnabledState: (Boolean) -> Unit = {}

    // Live CPU/RAM/GPU readouts on Home. Nullable rather than lateinit: the Home tab is rebuilt
    // whenever the theme changes, so these are re-pointed, and refreshStatus can land in between.
    private var homeStatsRefs: com.elitedarkkaiser.redmagic.ui.HomeTabUi.Refs? = null

    private var lastDisplayedRpm: Int = -1

    private var hardwareTabBuilt = false
    private var softwareTabBuilt = false
    private var settingsTabBuilt = false

    // Hardware tabs are gated behind root + a confirmed RedMagic 10 Pro: refreshStatus() keeps
    // these in sync with a live check, and any change while looking at a non-Home tab re-applies
    // the gate immediately.
    private var rootAvailable = false
    private var rootCheckedThisLaunch = false
    private var proAvailable = false
    private var currentTab = "home"

    /** False while the first-run guide is all this Activity shows, and the tabs do not exist. */
    private var mainUiLaunched = false

    private val settingsBackCallback =
        object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                switchTab(bottomBarTabs[bottomBarSelectedIndex.intValue])
            }
        }

    private var headerRef: TextView? = null
    private lateinit var homeTab: LinearLayout
    private lateinit var hardwareTab: LinearLayout
    private lateinit var softwareTab: LinearLayout
    private lateinit var settingsTab: LinearLayout
    private var magicKeyStatusLabelRef: TextView? = null

    private var dialogRefreshFanLed: (() -> Unit)? = null

    private var selectedCurve = "balanced"
    private var autoFanCurveEnabled = false

    private var fanLedEnabled = false
    private var fanLedEffect = "steady"
    private var fanLedColor = 1

    private var logoLedEnabled = false
    private var logoLedEffect = "steady"
    private var logoLedColor = 1

    private var shoulderLedEnabled = false
    private var shoulderLedEffect = "breathe"
    private var shoulderLedColor = 8

    // Material You: sampled from this Activity's theme, which RedMagicApplication has already
    // recolored with wallpaper-derived tones on Android 12+ (falls back to the seed palette in
    // Theme.RedmagicTools otherwise). Computed fresh on every access (rather than cached
    // with `by lazy`, as these used to be) so a Pure Black toggle's refreshTabColors() picks up
    // the new surface colours immediately on every one of the ~100 call sites that read these,
    // instead of every one of them keeping whatever value happened to be resolved the first time
    // any of them was ever read.
    private val bgColor: Int get() = m3.surface
    private val panelColor: Int get() = m3.surfaceContainerLow

    private val accent: Int get() = m3.primary

    private val textPrimary: Int get() = m3.onSurface
    private val textSecondary: Int get() = m3.onSurfaceVariant

    /** Material 3 Expressive tokens + component builders; see ui/M3.kt. */
    private val m3 by lazy { M3(this) }
    // Not `by lazy`: the palette can change while the Activity lives, and a cached first read
    // would pin this to whatever colour happened to be in force then.
    private var pendingPhoneStateResult: ((Boolean) -> Unit)? = null
    private val phoneStatePermissionLauncher =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
            pendingPhoneStateResult?.invoke(granted)
            pendingPhoneStateResult = null
        }

    private var pendingNotificationResult: ((Boolean) -> Unit)? = null
    private val notificationPermissionLauncher =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { _ ->
            // Whether one would be shown, which is what was wanted, and not only whether this
            // permission was given: the app can be silenced in the system's settings as well.
            pendingNotificationResult?.invoke(NotificationAccess.allowed(this))
            pendingNotificationResult = null
        }

    /**
     * Puts Android's own question about notifications to the user. Android 13 and later ask it,
     * and stop asking once it has been refused twice, in which case this reports straight back.
     */
    override fun requestNotifications(onResult: (Boolean) -> Unit) {
        if (NotificationAccess.granted(this)) {
            onResult(NotificationAccess.allowed(this))
            return
        }
        pendingNotificationResult = onResult
        notificationPermissionLauncher.launch(NotificationAccess.PERMISSION)
    }

    /** Call lighting's permission, for the setup guide's list as for the page that needs it. */
    override fun requestPhoneState(onResult: (Boolean) -> Unit) = ensurePhoneStatePermission(onResult)

    private val statusRefreshHandler = Handler(Looper.getMainLooper())

    /**
     * Which run of the status loop is current. Bumped by [startStatusRefreshLoop] so a pass still
     * in flight when the interval changes doesn't schedule a second loop alongside the new one.
     */
    private var statusLoopGeneration = 0
    private val readinessRequests = java.util.concurrent.atomic.AtomicLong()

    /** Reposts itself only once the pass it started has finished, rather than on a fixed clock. */
    private val statusRefreshRunnable = Runnable { refreshStatus(scheduleNext = true) }

    // Processor and memory poll on their own periods: they are plain file reads, so they can run
    // far faster than the root-shell status poll above, and the user sets each one separately.
    private val cpuRefreshRunnable = object : Runnable {
        override fun run() {
            refreshCpuStats()
            statusRefreshHandler.postDelayed(this, RefreshIntervals.cpu(this@MainActivity).toLong())
        }
    }
    private val memoryRefreshRunnable = object : Runnable {
        override fun run() {
            refreshMemoryStats()
            statusRefreshHandler.postDelayed(
                this, RefreshIntervals.memory(this@MainActivity).toLong()
            )
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.elitedarkkaiser.redmagic.ui.ThemePrefs.applyNightMode(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FreshInstallDefaults.prepare(this)

        // The baseline for onConfigurationChanged: without it the first change of any kind reads
        // as a scale change and rebuilds.
        resources.configuration.let {
            lastDensityDpi = it.densityDpi
            lastFontScale = it.fontScale
        }

        applyFullScreen()

        // Settings is reached from the floating button rather than the bar, so back has to bring
        // the user out of it -- otherwise the only way back to the app is to leave and return.
        // Enabled only while settings is showing, so back is left alone everywhere else rather
        // than being intercepted and re-dispatched.
        onBackPressedDispatcher.addCallback(this, settingsBackCallback)

        initDefaultTriggerMappingsStorage(this)

        // A new install opens on the guide, and the app is not built until the guide has been
        // gone through. Building it is what first asks for root, and the guide is where it is
        // said what root is for.
        if (com.elitedarkkaiser.redmagic.ui.FirstRunGuide.pending(this)) {
            val opened = com.elitedarkkaiser.redmagic.ui.FirstRunGuide.start(
                this, fresh = savedInstanceState == null
            ) { openAfterGuide() }
            // One that could not be put up is skipped, and the app opens as it always has.
            if (opened) return
        }

        DeviceScanActions.runBackgroundScan(this)

        // No blocking root/permission dialogs on launch — the Home tab's Device Compatibility
        // card and the hardware tabs' own root/device gate cover that in-line instead.
        launchMainUi()
        if (savedInstanceState == null) com.elitedarkkaiser.redmagic.ui.StartupSplash.show(this)
        // The guide, opened again from Settings, when this Activity was rebuilt under it.
        com.elitedarkkaiser.redmagic.ui.FirstRunGuide.restore(this, recreated = savedInstanceState != null)
    }

    /** Builds the app once the first-run guide has been gone through. */
    private fun openAfterGuide() {
        if (isDestroyed || mainUiLaunched) return
        DeviceScanActions.runBackgroundScan(this)
        launchMainUi()
        // What onResume does for a screen that is there when it runs, which this one was not.
        homeStatsRefs?.compat?.beginCheck()
        refreshStatus()
    }

    /**
     * Hides the status bar and lets the window draw edge to edge, so the app owns the whole screen
     * except the system navigation.
     *
     * Edge-to-edge has to come with it: hiding the bar alone would leave the window still fitted
     * to where it used to be, so the app would gain nothing but an empty strip. The bar stays
     * reachable — a swipe from the top shows it transiently, then it slides away again.
     */
    private fun applyFullScreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    /**
     * Makes this Activity's light/dark half match Settings' theme mode without recreating it.
     *
     * The wanted night bits -- forced by the setting, or the system's own for System -- are written
     * into this Activity's resources, and the theme is re-based so its attributes resolve against
     * them. Returns true if the mode actually changed. [rebase] re-bases even when the resources
     * already match, which is the case after the system has delivered a uiMode change itself.
     */
    private fun syncNightMode(rebase: Boolean): Boolean {
        val mask = android.content.res.Configuration.UI_MODE_NIGHT_MASK
        val wanted = when (com.elitedarkkaiser.redmagic.ui.ThemePrefs.themeMode(this)) {
            com.elitedarkkaiser.redmagic.ui.ThemePrefs.MODE_DARK -> android.content.res.Configuration.UI_MODE_NIGHT_YES
            com.elitedarkkaiser.redmagic.ui.ThemePrefs.MODE_LIGHT -> android.content.res.Configuration.UI_MODE_NIGHT_NO
            else -> android.content.res.Resources.getSystem().configuration.uiMode and mask
        }
        val current = resources.configuration
        val changed = (current.uiMode and mask) != wanted
        if (changed) {
            val updated = android.content.res.Configuration(current).apply {
                uiMode = (uiMode and mask.inv()) or wanted
            }
            @Suppress("DEPRECATION")
            resources.updateConfiguration(updated, resources.displayMetrics)
        }
        if (changed || rebase) {
            theme.rebase()
            com.elitedarkkaiser.redmagic.ui.Palette.invalidate()
            val light = wanted == android.content.res.Configuration.UI_MODE_NIGHT_NO
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightNavigationBars = light
                isAppearanceLightStatusBars = light
            }
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(m3.surface))
        }
        return changed
    }

    /** The scale the UI's pixel sizes were worked out at, to notice when it actually moves. */
    private var lastDensityDpi = 0
    private var lastFontScale = 0f

    /** Rebuilds the UI on a scale change, and on nothing else. */
    override fun onResume() {
        super.onResume()
        // Cheap enough to do unconditionally (a handful of SharedPreferences reads), and the
        // alternative -- a result contract on the playground -- would only cover the one screen
        // that happens to edit these today.
        glassEffectsState.value = com.elitedarkkaiser.redmagic.ui.GlassPrefs.effects(this)

        // Off the main thread: it may run a root shell. It usually does nothing at all -- see
        // reapplyIfModeChanged for the one case it exists for.
        Thread {
            com.elitedarkkaiser.redmagic.systemtheme.SystemThemeManager.reapplyIfModeChanged(this)
        }.start()
        if (homeStatsRefs != null) {
            homeStatsRefs?.compat?.beginCheck()
            refreshStatus()
        }
    }

    /** Reflow density changes and refresh the app palette when system configuration changes. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)

        val scaleChanged =
            newConfig.densityDpi != lastDensityDpi || newConfig.fontScale != lastFontScale
        lastDensityDpi = newConfig.densityDpi
        lastFontScale = newConfig.fontScale

        if (!scaleChanged) {
            // A system light/dark switch lands here too (uiMode is declared handled). The theme
            // is re-based on it, or on the forced mode the app's own setting asks for.
            runCatching { syncNightMode(rebase = true) }
            // An overlay change lands here rather than as a restart now. The app's own palette is
            // generated in process, but its seed can be the system accent (dynamic colour), so the
            // cache is dropped and the tabs repaint -- the same path the appearance settings use.
            com.elitedarkkaiser.redmagic.ui.Palette.invalidate()
            // The tabs do not exist while the first-run guide is all there is.
            if (mainUiLaunched) refreshTabColors()
            // The guide, where it is up, was drawn in the colours and at the size just left.
            com.elitedarkkaiser.redmagic.ui.FirstRunGuide.rebuild(this)
            return
        }
        if (DisplayDensity.confirmInProgress) return
        recreate()
    }

    /**
     * Re-hides the bar when the window comes back to the foreground. Returning from another app,
     * or from a dialog that took focus, otherwise leaves the status bar on screen for good.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyFullScreen()
    }

    private fun startStatusRefreshLoop() {
        statusLoopGeneration++
        statusRefreshHandler.removeCallbacks(statusRefreshRunnable)
        statusRefreshHandler.removeCallbacks(cpuRefreshRunnable)
        statusRefreshHandler.removeCallbacks(memoryRefreshRunnable)
        statusRefreshHandler.postDelayed(statusRefreshRunnable, statusRefreshIntervalMs.toLong())
        statusRefreshHandler.postDelayed(cpuRefreshRunnable, RefreshIntervals.cpu(this).toLong())
        statusRefreshHandler.postDelayed(memoryRefreshRunnable, RefreshIntervals.memory(this).toLong())
    }

    override fun onDestroy() {
        statusRefreshHandler.removeCallbacks(statusRefreshRunnable)
        statusRefreshHandler.removeCallbacks(cpuRefreshRunnable)
        statusRefreshHandler.removeCallbacks(memoryRefreshRunnable)
        barSettleHandler.removeCallbacks(settleBar)
        // Both keep this Activity by reference until told it has gone.
        com.elitedarkkaiser.redmagic.ui.PageHost.detach(this)
        com.elitedarkkaiser.redmagic.ui.SettingsTabUi.detach(this)
        super.onDestroy()
    }

    private fun showMagicKeyAppPicker(targetButton: Button) {
        MagicKeyAppPickerDialog.show(
            activity = this,
            targetButton = targetButton,
            statusLabel = magicKeyStatusLabelRef,
            applyLaunchAppMagicKeyMode = { pkg, label, statusLabel, sliderButton ->
                MagicKeyActions.applyLaunchAppMode(
                    activity = this,
                    pkg = pkg,
                    label = label,
                    statusLabel = statusLabel,
                    sliderButton = sliderButton,
                    refreshStatus = { refreshStatus() }
                )
            }
        )
    }

    private fun applyFanLedSelection(effect: String, color: Int) {
        when {
            // The rotation is a running loop rather than a single write, and the service is what
            // runs it — starting it is how the dialog previews one.
            color == FanLedCycle.CYCLE_COLOR -> HardwareServiceActions.startFanLed(this)
            effect.startsWith("preset:") -> applyFanPreset(effect.removePrefix("preset:"))
            else -> HardwareController.setFanLedEffect(effect, color)
        }
    }

    private fun launchMainUi() {
        mainUiLaunched = true
        fanPowerEnabled = isFanPowerEnabledStorage(this)
        statusRefreshIntervalMs = RefreshIntervals.status(this)

        glassBlurEnabledState.value = com.elitedarkkaiser.redmagic.ui.ThemePrefs.useGlassBlur(this)
        com.elitedarkkaiser.redmagic.ui.CardStyle.load(this)
        glassEffectsState.value = com.elitedarkkaiser.redmagic.ui.GlassPrefs.effects(this)
        dockedBarState.value = com.elitedarkkaiser.redmagic.ui.ThemePrefs.useDockedBar(this)
        edgeBlurState.value = com.elitedarkkaiser.redmagic.ui.ThemePrefs.useEdgeBlur(this)
        backgroundTypeState.value = runCatching {
            com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType.valueOf(
                com.elitedarkkaiser.redmagic.ui.ThemePrefs.backgroundAnimation(this)
            )
        }.getOrDefault(com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType.NONE)

        MainUiStartup.applySavedHardwareState(
            applySavedFanLedStateOnLaunch = {
                val state = savedFanLedStateStorage(this)
                fanLedEnabled = state.enabled
                fanLedEffect = state.effect
                fanLedColor = state.color
            },
            applySavedLogoLedStateOnLaunch = {
                val state = savedLogoLedStateStorage(this)
                logoLedEnabled = state.enabled
                logoLedEffect = state.effect
                logoLedColor = state.color
            },
            applySavedShoulderLedStateOnLaunch = {
                val state = savedShoulderLedStateStorage(this)
                shoulderLedEnabled = state.enabled
                shoulderLedEffect = state.effect
                shoulderLedColor = state.color
            },
            setUseFahrenheit = { value -> useFahrenheit = value },
            isUseFahrenheitSaved = { isUseFahrenheitStorage(this) }
        )

        val result = MainUiLauncher.launch(
            activity = this,
            dp = { value -> dp(value) },
            createHomeTab = { createHomeTab() },
            createHardwareTab = { createHardwareTab() },
            createSoftwareTab = { createSoftwareTab() },
            buildHeader = { screenHeader() },
            wrapWithGlassBar = { contentView -> glassBarHost(contentView) },
            onScrollDelta = { dy, y -> onContentScrollDelta(dy, y) }
        )

        // The bar becomes the way out of a page while one is open, so it has to be told.
        com.elitedarkkaiser.redmagic.ui.PageHost.onOpenPageChanged(this) { title ->
            openPageTitleState.value = title
            // A change of page starts with the bar out, as a change of tab does: a page opens,
            // and is rebuilt, at its top, and coming back from one is arriving on a screen again.
            barSettleHandler.removeCallbacks(settleBar)
            barCollapse.settle(collapsed = false)
        }
        // A page's own scrolling folds the bar the way the tabs' does.
        com.elitedarkkaiser.redmagic.ui.PageHost.onPageScrolled(this) { dy, y ->
            onContentScrollDelta(dy, y)
        }

        headerRef = result.header
        homeTab = result.homeTab
        hardwareTab = result.hardwareTab
        softwareTab = result.softwareTab
        settingsTab = result.settingsTab

        hardwareTabBuilt = false
        softwareTabBuilt = false

        // An optimistic seed from the last known state, so an already-qualified device doesn't
        // flash the hardware-tab gate before the first live refreshStatus() check (below) lands
        // and corrects it either way.
        rootAvailable = hasCachedRootAccessStorage(this)
        proAvailable = isRedMagic10ProStorage(this)

        switchTab("home")
        statusRefreshHandler.postDelayed({
            refreshStatus()
            startStatusRefreshLoop()
        }, 2500L)

        // Fail-safe for the loading overlay. The first refresh blocks on RootShell.hasRoot(),
        // which waits on the superuser prompt and sits there as long as the user takes to answer
        // it -- or forever if they never do. Clear the overlay regardless once that has had time
        // to land, so the worst case is stale "--" values rather than a spinner that never stops.
        statusRefreshHandler.postDelayed({ isInitialStatusLoad.value = false }, 12_000L)
        // Do not start background services just because the UI opened.
        // Game Mode starts from selected-app foreground events.
        // Charging Mode starts from boot, plug state, or explicit toggle.
    }

    private fun restoreFanCurveUiState() {
        selectedCurve = selectedCurveStorage(this)
        autoFanCurveEnabled = isAutoFanEnabledStorage(this)
        setAutoCurveChecked(autoFanCurveEnabled)

        if (autoFanCurveEnabled) {
            curveStatusText.text = "Automatic fan curve on"
        } else {
            curveStatusText.text = "$selectedCurve curve · manual"
        }

        refreshCurveSelection(selectedCurve)
        updateManualCurveUiState()
    }

    private fun createHomeTab(): LinearLayout {
        val result = com.elitedarkkaiser.redmagic.ui.HomeTabUi.create(
            com.elitedarkkaiser.redmagic.ui.HomeTabDeps(
                scrollTabContainer = { scrollTabContainer() },
                openTab = { tab -> switchTab(tab) },
                isRedMagic10Pro = { isRedMagic10ProStorage(this) },
                deviceCompatModelSummary = { deviceScanModelStorage(this) },
                hasRootAccess = { rootCheckedThisLaunch && rootAvailable },
                recheckDeviceCompatibility = { recheckDeviceCompatibility() }
            )
        )

        homeStatsRefs = result.refs

        return result.view
    }

    private fun coolingTabDeps(container: LinearLayout): com.elitedarkkaiser.redmagic.ui.CoolingTabDeps {
        return com.elitedarkkaiser.redmagic.ui.CoolingTabDeps(
                scrollTabContainer = { container },

                subtleLabel = { text -> subtleLabel(text) },

                getSelectedCurve = { selectedCurve },
                setSelectedCurve = { value -> selectedCurve = value },
                setSelectedCurveSaved = { value -> saveSelectedCurveStorage(this, value) },

                getAutoFanCurveEnabled = { autoFanCurveEnabled },
                setAutoFanCurveEnabled = { value -> autoFanCurveEnabled = value },
                setAutoFanEnabledSaved = { value -> saveAutoFanEnabledStorage(this, value) },

                getFanPowerEnabled = { fanPowerEnabled },
                setFanPowerEnabled = { value -> fanPowerEnabled = value },
                saveFanPowerEnabled = { value -> saveFanPowerEnabledStorage(this, value) },

                startAutoFanService = { HardwareServiceActions.startAutoFan(this) },
                stopAutoFanService = { HardwareServiceActions.stopAutoFan(this) },
                refreshStatus = { refreshStatus() },
                updateManualCurveUiState = { updateManualCurveUiState() }
            )
    }

    private fun assignCoolingRefs(refs: com.elitedarkkaiser.redmagic.ui.CoolingTabUi.Refs) {
        curveStatusText = refs.curveStatusText
        fanSeek = refs.fanSeek
        autoCurveCheck = refs.autoCurveCheck
        fanPowerSwitch = refs.fanPowerSwitch
        setFanPowerChecked = refs.setFanPowerChecked
        setAutoCurveChecked = refs.setAutoCurveChecked
        syncFanLevel = refs.syncFanLevel
        refreshCurveSelection = refs.refreshCurveSelection
        setCurveControlsEnabled = refs.setCurveControlsEnabled
        applyFanEnabledState = refs.applyFanEnabledState
    }

    private fun applyFanLedPreviewIfEnabled() {
        if (fanLedEnabled) {
            applyFanLedSelection(fanLedEffect, fanLedColor)
        } else {
            HardwareController.setFanLedEnabled(false)
        }
    }

    private fun applyLogoLedPreviewIfEnabled() {
        if (logoLedEnabled) {
            HardwareController.setLogoLedEffect(logoLedEffect, logoLedColor)
        } else {
            HardwareController.setLogoLedEnabled(false)
        }
    }

    private fun applyShoulderLedPreviewIfEnabled() {
        if (shoulderLedEnabled) {
            HardwareController.setShoulderLedEffect(shoulderLedEffect, shoulderLedColor)
        } else {
            HardwareController.setShoulderLedEnabled(false)
        }
    }

    /** Hardware, which is now all of it: cooling, the Magic Key and triggers, and lighting. */
    private fun createHardwareTab(): LinearLayout {
        val container = scrollTabContainer()

        val cooling = com.elitedarkkaiser.redmagic.ui.CoolingTabUi.create(coolingTabDeps(container))
        assignCoolingRefs(cooling.refs)

        addHardwareSections(container)
        val lightingCards = addLightingSections(container)

        // Each master-switch section as one of Iconify's home cards, opening it as a page.
        com.elitedarkkaiser.redmagic.ui.SectionPages.convert(this, container,
            lightingCards + com.elitedarkkaiser.redmagic.ui.GameTriggerUi.card(this) +
                com.elitedarkkaiser.redmagic.ui.HardwareCards.additional(this),
            decorate = { com.elitedarkkaiser.redmagic.ui.HardwareCards.decorate(this, it) },
            chips = com.elitedarkkaiser.redmagic.ui.HardwareCards.chips())

        return container
    }

    /** The Magic Key, triggers and haptics. */
    private fun addHardwareSections(container: LinearLayout) {
        val result = com.elitedarkkaiser.redmagic.ui.HardwareTabUi.create(
            this,
            com.elitedarkkaiser.redmagic.ui.HardwareTabDeps(
                scrollTabContainer = { container },

                showTriggerSetupDialog = { onChanged -> TriggerSetupDialog.show(this, onChanged) },
                enableTriggersAndService = {
                    val ok = HardwareController.enableTriggers()
                    HardwareServiceActions.startTriggers(this)
                    refreshStatus()
                    // Said only when it worked: the switch flips back on its own when it didn't,
                    // and "enabled" beside a switch that is off read as the app contradicting itself.
                    if (ok) Toast.makeText(this, "Triggers enabled", Toast.LENGTH_SHORT).show()
                    else com.elitedarkkaiser.redmagic.ui.UiToast.error(
                        this, "Couldn't turn on the triggers. Check root access."
                    )
                },
                disableTriggersAndService = {
                    HardwareServiceActions.stopTriggers(this)
                    refreshStatus()
                    Toast.makeText(this, "Triggers disabled", Toast.LENGTH_SHORT).show()
                },
                isTriggersEnabled = { HardwareController.isTriggersEnabled() },
                testHaptic = {
                    // At the strength the slider is set to, or the test would feel nothing like
                    // what the triggers actually do.
                    val strength = HapticStrength.get(this)
                    Thread {
                        HardwareController.vibrate(
                            durationMs = 100,
                            gain = HapticStrength.scale(220, strength)
                        )
                    }.start()
                    Toast.makeText(
                        this,
                        if (strength <= HapticStrength.OFF) "Strength is off"
                        else "Haptic test sent",
                        Toast.LENGTH_SHORT
                    ).show()
                },

                readMagicKeyModeLabel = { MagicKeyActions.readModeLabel(this) },
                applyMagicKeyMode = { label, statusLabel, sliderButton ->
                    MagicKeyActions.applyMode(
                        activity = this,
                        label = label,
                        statusLabel = statusLabel,
                        sliderButton = sliderButton,
                        refreshStatus = { refreshStatus() }
                    )
                },
                disableMagicKeyMode = { statusLabel, sliderButton ->
                    MagicKeyActions.disableMode(
                        activity = this,
                        statusLabel = statusLabel,
                        sliderButton = sliderButton,
                        refreshStatus = { refreshStatus() }
                    )
                },
                resolveMagicKeyAppLabel = { pkg -> MagicKeyActions.resolveAppLabel(this, pkg) },
                savedMagicKeyAppPackage = { savedMagicKeyAppPackageStorage(this) },
                showMagicKeyAppPicker = { button -> showMagicKeyAppPicker(button) }
            )
        )

        magicKeyStatusLabelRef = result.refs.magicKeyStatusLabel
    }

    /** LED zones, Game Mode, call lighting and charging mode. */
    private fun addLightingSections(container: LinearLayout): List<com.elitedarkkaiser.redmagic.ui.IconifyGrid.Item> =
        com.elitedarkkaiser.redmagic.ui.LightingTabUi.create(
            this,
            com.elitedarkkaiser.redmagic.ui.LightingTabDeps(
                scrollTabContainer = { container },
                getFanLedEnabled = { fanLedEnabled },
                setFanLedEnabled = { enabled ->
                    fanLedEnabled = enabled
                    saveFanLedStateStorage(this, LedState(enabled, fanLedEffect, fanLedColor))
                    applyFanLedPreviewIfEnabled()
                    if (fanLedEnabled || logoLedEnabled || shoulderLedEnabled)
                        HardwareServiceActions.startFanLed(this)
                    else HardwareServiceActions.stopFanLed(this)
                },
                getLogoLedEnabled = { logoLedEnabled },
                setLogoLedEnabled = { enabled ->
                    logoLedEnabled = enabled
                    saveLogoLedStateStorage(this, LedState(enabled, logoLedEffect, logoLedColor))
                    applyLogoLedPreviewIfEnabled()
                    if (fanLedEnabled || logoLedEnabled || shoulderLedEnabled)
                        HardwareServiceActions.startFanLed(this)
                    else HardwareServiceActions.stopFanLed(this)
                },
                getShoulderLedEnabled = { shoulderLedEnabled },
                setShoulderLedEnabled = { enabled ->
                    shoulderLedEnabled = enabled
                    saveShoulderLedStateStorage(this, LedState(enabled, shoulderLedEffect, shoulderLedColor))
                    applyShoulderLedPreviewIfEnabled()
                    if (fanLedEnabled || logoLedEnabled || shoulderLedEnabled)
                        HardwareServiceActions.startFanLed(this)
                    else HardwareServiceActions.stopFanLed(this)
                },
                getGameModeEnabled = { MasterSwitches.gameModeEnabled(this) },
                setGameModeEnabled = { MasterSwitches.setGameModeEnabled(this, it) },
                showFanLedDialog = { showFanLedDialog() },
                showLogoLedDialog = { showLogoLedDialog() },
                showShoulderLedDialog = { showShoulderLedDialog() },
                showGameModeAppPicker = { showGamePickerDialogUI(this) {} },
                gameModeEditor = {
                    GameModeUi.editor(this, getSavedGameModeProfileStorage(this)) { profile ->
                        saveGameModeProfileStorage(this, profile)
                        GameModeActions.startServiceSilentlyIfPermitted(this)
                    }
                },
                gameModeAppsSummary = { gameModeAppsSummaryStorage(this) },

                getChargingLedEnabled = { ChargingLedState.isEnabled(this) },
                setChargingLedEnabled = { enabled ->
                    ChargingLedState.setEnabled(this, enabled)
                    HardwareServiceActions.startChargingMode(this)
                },
                chargingEditor = { ChargingLedActions.editor(this) },
                getCallLightingEnabled = { CallLightingState.isEnabled(this) },
                setCallLightingEnabled = { enabled ->
                    CallLightingState.setEnabled(this, enabled)
                    if (enabled) {
                        // The service watches the phone, which needs READ_PHONE_STATE granted at
                        // runtime -- starting it without that used to crash the app on create.
                        ensurePhoneStatePermission { granted ->
                            if (granted) {
                                HardwareServiceActions.startCallLighting(this)
                            } else {
                                CallLightingState.setEnabled(this, false)
                                com.elitedarkkaiser.redmagic.ui.UiToast.error(
                                    this,
                                    "Call lighting needs phone permission"
                                )
                            }
                        }
                    } else {
                        CallLightingState.setActive(this, false)
                        HardwareServiceActions.stopCallLighting(this)
                    }
                },
                getPauseFanDuringCalls = { CallLightingState.shouldPauseFanDuringCalls(this) },
                setPauseFanDuringCalls = { enabled ->
                    CallLightingState.setPauseFanDuringCalls(this, enabled)
                },
                callLightingEditor = { CallLightingProfileUi.editor(this) }
            )
        ).lightCards

    private fun createSettingsTab(): LinearLayout {
        return com.elitedarkkaiser.redmagic.ui.SettingsTabUi.create(
            com.elitedarkkaiser.redmagic.ui.SettingsTabDeps(
                scrollTabContainer = { scrollTabContainer() },
                activity = { this },

                // Switched in place: the night bits go into this Activity's resources, the theme is
                // re-based on them, and the tabs repaint -- no restart.
                restartForTheme = {
                    val switched = runCatching { syncNightMode(rebase = false) }
                    when {
                        switched.isFailure -> recreate()
                        switched.getOrDefault(false) -> refreshTabColors()
                    }
                },
                onGlassBlurChanged = { value -> glassBlurEnabledState.value = value },
                onBarStyleChanged = { value -> dockedBarState.value = value },
                onEdgeBlurChanged = { value -> edgeBlurState.value = value },
                onGlassEffectsChanged = { value -> glassEffectsState.value = value },
                onBackgroundAnimationChanged = { type -> backgroundTypeState.value = type },
                onPureBlackChanged = { refreshTabColors() },
                onPaletteChanged = {
                    com.elitedarkkaiser.redmagic.ui.Palette.invalidate()
                    refreshTabColors()
                },

                getUseFahrenheit = { useFahrenheit },
                setUseFahrenheit = { value -> useFahrenheit = value },
                saveUseFahrenheit = { value -> saveUseFahrenheitStorage(this, value) },
                refreshStatus = { refreshStatus() },
                onRefreshIntervalsChanged = {
                    statusRefreshIntervalMs = RefreshIntervals.status(this)
                    startStatusRefreshLoop()
                }
            )
        ).view
    }

    /**
     * Gets READ_PHONE_STATE, then reports back on the main thread.
     *
     * Root first, because this app has it and it costs no dialog; the ordinary runtime prompt is
     * the fallback. [onResult] runs either way, so the caller can put its switch back if refused.
     */
    private fun ensurePhoneStatePermission(onResult: (Boolean) -> Unit) {
        if (CallLightingPermission.granted(this)) {
            onResult(true)
            return
        }
        Thread {
            // Only where root has been given already. Asking for it here would put the root
            // manager's question in front of someone who asked for something else.
            val viaRoot = hasCachedRootAccessStorage(this) && CallLightingPermission.grantWithRoot(this)
            runOnUiThread {
                if (viaRoot) {
                    onResult(true)
                } else {
                    pendingPhoneStateResult = onResult
                    phoneStatePermissionLauncher.launch(CallLightingPermission.PERMISSION)
                }
            }
        }.start()
    }

    private fun createSoftwareTab(): LinearLayout {
        return com.elitedarkkaiser.redmagic.ui.SoftwareTabUi.create(
            com.elitedarkkaiser.redmagic.ui.SoftwareTabDeps(
                scrollTabContainer = { scrollTabContainer() },
                activity = { this }
            )
        ).view
    }

    private fun showLogoLedDialog() {
        LogoLedDialogUi.show(this, LedState(logoLedEnabled, logoLedEffect, logoLedColor),
            onChanged = { state ->
                logoLedEffect = state.effect
                logoLedColor = state.color
                saveLogoLedStateStorage(this, LedState(logoLedEnabled, logoLedEffect, logoLedColor))
                applyLogoLedPreviewIfEnabled()
            },
            onClosed = {
                if (fanLedEnabled || logoLedEnabled || shoulderLedEnabled)
                    HardwareServiceActions.startFanLed(this)
                else HardwareServiceActions.stopFanLed(this)
            })
    }

    private fun showShoulderLedDialog() {
        ShoulderLedDialogUi.show(this, LedState(shoulderLedEnabled, shoulderLedEffect, shoulderLedColor),
            onChanged = { state ->
                shoulderLedEffect = state.effect
                shoulderLedColor = state.color
                saveShoulderLedStateStorage(this, LedState(shoulderLedEnabled, shoulderLedEffect, shoulderLedColor))
                applyShoulderLedPreviewIfEnabled()
            },
            onClosed = {
                if (fanLedEnabled || logoLedEnabled || shoulderLedEnabled)
                    HardwareServiceActions.startFanLed(this)
                else HardwareServiceActions.stopFanLed(this)
            })
    }

    private fun showFanLedDialog() {
        FanLedDialogUi.showFanLedDialog(
            activity = this,
            currentEffect = { fanLedEffect },
            currentColor = { fanLedColor },
            setEffect = { value -> fanLedEffect = value },
            setColor = { value -> fanLedColor = value },
            applyPreviewIfEnabled = { applyFanLedPreviewIfEnabled() },
            saveState = { saveFanLedStateStorage(this, LedState(fanLedEnabled, fanLedEffect, fanLedColor)) },
            startFanLedService = { HardwareServiceActions.startFanLed(this) },
            stopFanLedService = { HardwareServiceActions.stopFanLed(this) },
            anyLedEnabled = { fanLedEnabled || logoLedEnabled || shoulderLedEnabled },
            setDialogRefresh = { callback -> dialogRefreshFanLed = callback },
            deps = FanLedDialogUi.Deps(
                colorDot = { colorId, hex, onClick -> colorDot(colorId, hex, onClick) },
                colorDotDrawable = { hex, selected -> colorDotDrawable(hex, selected) }
            )
        )
    }

    private fun applyFanPreset(effectValue: String) {
        fanLedEnabled = true
        fanLedEffect = "preset:$effectValue"
        fanLedColor = -1

        HardwareController.setFanLedStockPreset(effectValue)
        dialogRefreshFanLed?.invoke()
    }

    private fun colorDot(colorId: Int, hex: String, onClick: () -> Unit): View {
        return View(this).apply {
            val size = dp(42)
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = colorDotDrawable(hex, fanLedColor == colorId)
            setOnClickListener { onClick() }
        }
    }

    /**
     * An LED colour swatch. The fill is the LED's own colour -- data, not theme -- but the ring
     * marking the selected one is onSurface, which contrasts with the page in either theme where
     * the white it used to be vanished on a light one.
     */
    private fun colorDotDrawable(hex: String, selected: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(hex))
            setStroke(dp(3), if (selected) m3.onSurface else Color.TRANSPARENT)
        }
    }

    /**
     * Swaps [oldTab] for [newTab] at the same position in the shared content column rather than
     * at a hardcoded index — that column also holds the screen-title header and the other tabs,
     * so positions aren't fixed.
     */
    private fun replaceTab(oldTab: LinearLayout, newTab: LinearLayout): LinearLayout {
        val parent = oldTab.parent as ViewGroup
        val index = parent.indexOfChild(oldTab)
        parent.removeViewAt(index)
        parent.addView(newTab, index)
        return newTab
    }

    /**
     * Rebuilds every tab's Views from scratch so a colour-only appearance change (Pure Black)
     * takes effect immediately, rather than the recreate() theme mode and dynamic colour still
     * need (both only take hold on a fresh Activity: night-mode resource qualifiers and the
     * DynamicColors precondition are both resolved once, at Activity creation).
     */
    private fun refreshTabColors() {
        homeTab = replaceTab(homeTab, createHomeTab())
        hardwareTabBuilt = false
        softwareTabBuilt = false
        settingsTabBuilt = false
        switchTab(currentTab)
        refreshStatus()
        appearanceVersion.intValue++
    }

    private fun switchTab(tab: String) {
        currentTab = tab

        // Every hardware tab needs root on a confirmed RedMagic 10 Pro; without either, show a
        // gate instead of building the real UI (which would just fail silently on the wrong
        // hardware or without permission). Leaving xTabBuilt false means the real tab gets built
        // fresh the next time it's opened with both available.
        val gated = tab != "home" && (!rootAvailable || !proAvailable)

        when (tab) {
            "hardware" -> {
                if (gated) {
                    hardwareTab = replaceTab(hardwareTab, createRootGateTab("Hardware"))
                    hardwareTabBuilt = false
                } else if (!hardwareTabBuilt) {
                    hardwareTab = replaceTab(hardwareTab, createHardwareTab())
                    hardwareTabBuilt = true
                    restoreFanCurveUiState()
                }
            }

            "settings" -> {
                if (!settingsTabBuilt) {
                    settingsTab = replaceTab(settingsTab, createSettingsTab())
                    settingsTabBuilt = true
                }
            }

            "software" -> {
                if (gated) {
                    softwareTab = replaceTab(softwareTab, createRootGateTab("Software"))
                    softwareTabBuilt = false
                } else if (!softwareTabBuilt) {
                    softwareTab = replaceTab(softwareTab, createSoftwareTab())
                    softwareTabBuilt = true
                }
            }

        }

        homeTab.visibility = if (tab == "home") View.VISIBLE else View.GONE
        hardwareTab.visibility = if (tab == "hardware") View.VISIBLE else View.GONE
        softwareTab.visibility = if (tab == "software") View.VISIBLE else View.GONE
        settingsTab.visibility = if (tab == "settings") View.VISIBLE else View.GONE

        animateTabIn(tab)

        headerRef?.text = screenTitles[tab] ?: "RedMagic"
        // Settings has no tab in the bar, so leave the selection where it was: the bar still shows
        // which destination you will return to.
        val barIndex = bottomBarTabs.indexOf(tab)
        if (barIndex >= 0) bottomBarSelectedIndex.intValue = barIndex
        settingsBackCallback.isEnabled = tab == "settings"
        isOnSettingsTab.value = tab == "settings"
        // A new screen starts with the bar out, whatever the last one's scrolling left it as.
        barSettleHandler.removeCallbacks(settleBar)
        barCollapse.settle(collapsed = false)
    }

    /**
     * The order the destinations sit in, which is what decides which way a switch moves.
     *
     * Settings is last rather than absent: it has no tab in the bar, but it is still somewhere you
     * go and come back from, and having it off the end means it enters from the same side every
     * time and leaves from the other.
     */
    private val tabOrder = listOf("home", "hardware", "software", "settings")

    /** Where the last switch left us, so the next one knows its direction. */
    private var lastTabIndex = 0

    /** Slides the newly shown tab in from the side it came from. */
    private fun animateTabIn(tab: String) {
        val index = tabOrder.indexOf(tab)
        if (index < 0) return
        val previous = lastTabIndex
        lastTabIndex = index
        if (index == previous) return

        val view = when (tab) {
            "hardware" -> hardwareTab
            "software" -> softwareTab
            "settings" -> settingsTab
            else -> homeTab
        }
        val from = if (index > previous) dp(28).toFloat() else -dp(28).toFloat()
        // On Settings' motion intensity springs: Q-bouncy runs past centre and settles back.
        com.elitedarkkaiser.redmagic.ui.MotionPrefs.slideIn(view, from)
    }

    /**
     * Stands in for a hardware tab's real UI while it's gated — M3 Expressive style. Reads
     * rootAvailable/proAvailable directly since it's always (re)built right after they change.
     */
    private fun createRootGateTab(tabLabel: String): LinearLayout {
        val container = scrollTabContainer()

        val gateTitle = if (!proAvailable) "Unsupported device" else "Root access required"
        val gateBody = when {
            !proAvailable && !rootAvailable -> "Needs a RedMagic 10 Pro with root."
            !proAvailable -> "$tabLabel is only supported on the RedMagic 10 Pro."
            else -> "Needs root. Grant it, then recheck from Home."
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(32))
            background = m3.cardShape(m3.rowSurface, M3.Metrics.groupCorner)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }

            addView(com.elitedarkkaiser.redmagic.ui.ShapeChip(this@MainActivity,
                com.elitedarkkaiser.redmagic.ui.Icons.XMARK, m3.errorContainer, m3.onErrorContainer, 28f,
                com.elitedarkkaiser.redmagic.ui.CardShape.SOFT_BURST), LinearLayout.LayoutParams(dp(64), dp(64)))

            addView(TextView(this@MainActivity).apply {
                text = gateTitle
                gravity = Gravity.CENTER
                m3.styleText(this, M3.Type.titleLarge, m3.onSurface)
                setPadding(0, dp(24), 0, dp(8))
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))

            addView(TextView(this@MainActivity).apply {
                text = gateBody
                gravity = Gravity.CENTER
                m3.styleText(this, M3.Type.bodyMedium, m3.onSurfaceVariant)
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))

            addView(View(this@MainActivity), LinearLayout.LayoutParams(1, dp(24)))

            addView(m3.button(
                "Go to Home", M3.ButtonKind.Tonal, M3.ButtonSize.Medium
            ) { switchTab("home") }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        container.addView(card)
        return container
    }

    // Tab identifiers in the order the glass bar displays/drags across them.
    private val bottomBarTabs = listOf("home", "hardware", "software")
    private val screenTitles = mapOf(
        "home" to "RedMagic",
        "hardware" to "Hardware",
        "software" to "Software",
        "settings" to "Settings"
    )

    /**
     * The large top app bar's title -- headlineMedium, regular weight -- naming the current screen,
     * on the 16dp keyline the content under it starts from. PageHost titles a page the same way,
     * at the same height, so moving between a tab and a page never moves the title.
     */
    private fun screenHeader(): TextView {
        return TextView(this).apply {
            // Iconify's expanded top app bar title: 32sp SemiBold (titleLarge scaled up).
            m3.styleText(this, M3.Type.headlineLarge, m3.onSurface)
            setPadding(dp(8), dp(4), dp(8), dp(24))
        }
    }
    private val bottomBarSelectedIndex = mutableIntStateOf(0)

    /**
     * True while Settings is the visible tab. Settings has no bar tab of its own (reached only via
     * the FAB), so [switchTab] updates this directly rather than it falling out of
     * [bottomBarSelectedIndex] the way the real bar tabs do -- read by the bar to mark Settings as
     * the selected destination and take the indicator off the tab it was opened from.
     */
    private val isOnSettingsTab = mutableStateOf(false)

    /**
     * How far the tab bar has folded down to the one bubble it leaves, whichever style of bar it
     * is. The content scroll says where it should be heading, and the bar follows on a spring.
     */
    private val barCollapse = com.elitedarkkaiser.redmagic.ui.glassbar.BarCollapseState()

    /** Which way the content last moved, which decides where the bar settles. */
    private var barScrollingDown = false

    private val barSettleHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * Runs once the content has been still for [BAR_SETTLE_DELAY_MS]: a finger lifted, or a fling
     * run out. A bar left part way finishes the way the scroll was going, unless the scroll had
     * barely asked for it, in which case it goes back.
     */
    private val settleBar = Runnable {
        val heading = barCollapse.target
        barCollapse.settle(
            collapsed = if (barScrollingDown) heading > 0.25f else heading > 0.75f
        )
    }

    private fun onContentScrollDelta(deltaPx: Int, scrollY: Int) {
        if (deltaPx == 0) return
        barSettleHandler.removeCallbacks(settleBar)
        // Back at the top there is nothing left to make room for, so the bar comes out.
        if (scrollY <= dp(8)) {
            barCollapse.settle(collapsed = false)
            return
        }
        barScrollingDown = deltaPx > 0
        barCollapse.scrollBy(deltaPx / resources.displayMetrics.density)
        barSettleHandler.postDelayed(settleBar, BAR_SETTLE_DELAY_MS)
    }

    /**
     * Settings options that only affect the glass-bar Compose layer (see glassBarHost) rather
     * than any of this app's hand-drawn Views. Read live by that Compose content instead of the
     * plain ThemePrefs value it used to read once, so toggling either updates the screen
     * immediately -- unlike theme mode or dynamic colour, which only take effect on a fresh
     * Activity (see restartForTheme) since Android resolves both once, at Activity creation.
     */
    private val glassBlurEnabledState = mutableStateOf(false)

    /** Whether content blurs under the top edge and the bottom bar; swapped live from Settings. */
    private val edgeBlurState = mutableStateOf(true)
    private val backgroundTypeState =
        mutableStateOf(com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType.NONE)

    /**
     * Bumped by [refreshTabColors] purely so the glass bar's Compose content (see glassBarHost)
     * recomposes alongside the hand-drawn tabs it rebuilds -- its own colours are plain (non-State)
     * property reads, so without this nothing would tell that Compose tree a Pure Black toggle had
     * changed them, and it would keep showing whatever it first composed with until the next
     * genuine recreate().
     */
    private val appearanceVersion = mutableIntStateOf(0)

    /**
     * True until the first [refreshStatus] pass lands. Home renders "--" placeholders until then,
     * so the loading overlay covers exactly that window and nothing after it: later refreshes
     * update values in place and must not flash the overlay again.
     */
    private val isInitialStatusLoad = mutableStateOf(true)

    /** Which bottom bar is drawn; swapped live from Settings. */
    private val dockedBarState = mutableStateOf(false)

    /** What the loading screen says it is waiting on. */
    private val loadingMessageState = mutableStateOf("Starting up…")

    /**
     * The blur/refraction numbers the glass bars are drawn with, as set in the Glass playground.
     * Held as state so the bars redraw with new values on the next frame; reloaded in [onResume]
     * because the playground is an Activity of its own, and coming back from it is the moment its
     * changes have to land.
     */
    private val glassEffectsState =
        mutableStateOf(com.elitedarkkaiser.redmagic.ui.GlassPrefs.DEFAULT)

    /**
     * The name of the page open over the tabs, or null when none is.
     *
     * Drives the bottom bar's back mode: while a page is open the bar stops being a tab row and
     * becomes the way out of it, carrying the page's name. Kept by
     * [PageHost][com.elitedarkkaiser.redmagic.ui.PageHost], which is what opens and closes them.
     */
    private val openPageTitleState = mutableStateOf<String?>(null)

    /**
     * NPatch-style (github.com/Gio470/NPatch, branch `miuix`) floating glass bottom bar, ported
     * to Compose/View interop in [com.elitedarkkaiser.redmagic.ui.glassbar.GlassBottomBar] since
     * the rest of this app is plain Android Views. Replaces the old hand-drawn pill nav row.
     */
    /**
     * Wraps the app's classic-View content in a Compose host so the glass bar can record it into
     * the backdrop layer it samples — the bar only refracts content that lives inside its own
     * Compose tree (see GlassBarScaffold).
     */
    private fun glassBarHost(contentView: View): View {
        val content = contentView
        return ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                // Read only to subscribe this composition to it -- see appearanceVersion's own
                // doc for why a plain read (the value itself is unused) is what forces the colours
                // below to be recomputed after a Pure Black toggle.
                appearanceVersion.intValue
                val colors = GlassBottomBarColors(
                    background = ComposeColor(bgColor),
                    container = ComposeColor(panelColor),
                    // The vivid accent rather than the plain one: this is the colour that has to
                    // tell a selected tab from two unselected ones, and a tonal primary is too
                    // close to onSurface in a dark palette to do it. See M3.primaryVivid.
                    accent = ComposeColor(m3.primaryVivid),
                    onSurface = ComposeColor(textPrimary),
                    onSurfaceVariant = ComposeColor(textSecondary),
                    // Derived from the resolved surface rather than the night-mode flag, so it
                    // still holds when Material You recolours the theme from the wallpaper.
                    isLightTheme = MaterialColors.isColorLight(bgColor),
                    secondaryAccent = ComposeColor(m3.secondary),
                    tertiaryAccent = ComposeColor(m3.tertiary),
                    // What Dynamic tint colours the glass with: the accent as the theme has it.
                    tintSource = ComposeColor(m3.primary)
                )
                GlassBarScaffold(
                    contentView = content,
                    backgroundType = backgroundTypeState.value,
                    isBlurEnabled = com.elitedarkkaiser.redmagic.ui.glassbar.isGlassBlurSupported() &&
                        glassBlurEnabledState.value,
                    // Home is the only tab that shows loading placeholders.
                    isLoading = {
                        isInitialStatusLoad.value && bottomBarSelectedIndex.intValue == 0
                    },
                    collapse = barCollapse,
                    onSettings = {
                        com.elitedarkkaiser.redmagic.ui.UiSounds.play(
                            this@MainActivity, com.elitedarkkaiser.redmagic.ui.UiSounds.Sound.TAB
                        )
                        com.elitedarkkaiser.redmagic.ui.UiHaptics.perform(
                            window.decorView, com.elitedarkkaiser.redmagic.ui.UiHaptics.Kind.NAV
                        )
                        // Tapped again from Settings: back to the tab it was opened from.
                        switchTab(
                            if (isOnSettingsTab.value) bottomBarTabs[bottomBarSelectedIndex.intValue]
                            else "settings"
                        )
                    },
                    isOnSettings = { isOnSettingsTab.value },
                    // The folded bar's bubble was tapped. The bar brings itself back out; this is
                    // the tap's sound and vibration.
                    onBarExpand = {
                        com.elitedarkkaiser.redmagic.ui.UiSounds.play(
                            this@MainActivity, com.elitedarkkaiser.redmagic.ui.UiSounds.Sound.CLICK
                        )
                        com.elitedarkkaiser.redmagic.ui.UiHaptics.perform(
                            window.decorView, com.elitedarkkaiser.redmagic.ui.UiHaptics.Kind.TAP
                        )
                    },
                    dockedBar = { dockedBarState.value },
                    edgeBlur = { edgeBlurState.value },
                    loadingMessage = { loadingMessageState.value },
                    effects = { glassEffectsState.value },
                    backTitle = { openPageTitleState.value },
                    onBack = {
                        com.elitedarkkaiser.redmagic.ui.UiHaptics.perform(
                            window.decorView, com.elitedarkkaiser.redmagic.ui.UiHaptics.Kind.TAP
                        )
                        com.elitedarkkaiser.redmagic.ui.PageHost.popTop(this@MainActivity)
                    },
                    // One per entry in bottomBarTabs, in the same order: onSelected indexes
                    // straight into that list, so a bar with more tabs than the list has walks off
                    // the end of it.
                    tabs = listOf(
                        GlassBottomBarTab(
                            com.elitedarkkaiser.redmagic.ui.Icons.HOME, "Home"
                        ),
                        GlassBottomBarTab(
                            com.elitedarkkaiser.redmagic.ui.Icons.HARDWARE, "Hardware"
                        ),
                        // laptop-code: the nearest thing the set has to the screen-with-<\/> this
                        // tab was given, and now from the same font as every other icon rather
                        // than the one hand-authored vector it used to need.
                        GlassBottomBarTab(
                            com.elitedarkkaiser.redmagic.ui.Icons.SOFTWARE, "Software"
                        )
                    ),
                    selectedIndex = { bottomBarSelectedIndex.intValue },
                    onSelected = { index ->
                        // The bar reports its index again when it is moved to the one already
                        // showing; only a real change of tab makes a sound.
                        if (bottomBarSelectedIndex.intValue != index || isOnSettingsTab.value) {
                            com.elitedarkkaiser.redmagic.ui.UiSounds.play(
                                this@MainActivity, com.elitedarkkaiser.redmagic.ui.UiSounds.Sound.TAB
                            )
                            com.elitedarkkaiser.redmagic.ui.UiHaptics.perform(
                                window.decorView, com.elitedarkkaiser.redmagic.ui.UiHaptics.Kind.NAV
                            )
                        }
                        bottomBarSelectedIndex.intValue = index
                        switchTab(bottomBarTabs[index])
                    },
                    colors = colors
                )
            }
        }
    }

    private fun updateManualCurveUiState() {
        setCurveControlsEnabled(!autoFanCurveEnabled)
    }

    /** See the use site in [refreshStatus]: the icon pack's system-side file, written once. */
    @Volatile
    private var ensuredIconPackSystemCopy = false

    private fun refreshStatus(scheduleNext: Boolean = false) {
        val generation = statusLoopGeneration
        val request = readinessRequests.incrementAndGet()
        Thread {
          try {
            // A live check every cycle, not just an OR against the cache — the cache alone would
            // latch "granted" forever the moment it was ever true, even after root is revoked in
            // Magisk/KernelSU later. Keeping the cache in sync (not only ever writing true) makes
            // it a fresh "last known" value again rather than a one-way ratchet.
            if (isInitialStatusLoad.value) {
                runOnUiThread { loadingMessageState.value = "Checking root access…" }
            }
            val rooted = RootShell.hasRoot()
            val isPro = isRedMagic10ProStorage(this)
            if (rooted && isPro) FreshInstallDefaults.initializeDeviceControls(this)
            if (rooted && !ensuredIconPackSystemCopy) {
                ensuredIconPackSystemCopy = true
                runCatching {
                    com.elitedarkkaiser.redmagic.xposed.IconPackSettings.ensureSystemCopy(this)
                }
            }
            setCachedRootAccessStorage(this, rooted)
            val compatModelSummary = deviceScanModelStorage(this)
            // The fan's enable node is not the master switch, and reading it as one is what made
            // the Cooling tab fight itself: setFanLevel(0) writes `0 > fan_enable` as well as the
            // level, so a fan sitting at level 0 -- a perfectly ordinary place for the slider, and
            // where the Quiet curve parks it below 95F -- reads back as "off". Taken as intent
            // that switched the master off, which folded the Fan section shut mid-drag and stood
            // auto mode down with it.
            val fanReadStartedAt = android.os.SystemClock.uptimeMillis()
            val fan = HardwareController.readFanStatus()
            val fanEnabled = fan.enabled
            val fanLevel = fan.level ?: 0
            val fanIntent = if (fanLevel > 0) fanEnabled else fanPowerEnabled
            // Kept in sync rather than only ever written true, so the fan being switched off from
            // outside the app (Magic Key, another root tool) is picked up rather than latched past
            // -- but never from a reading a write has already overtaken, or the app persists the
            // state from before the user's own tap and restores it on the next launch.
            if (HardwareController.fanStateSettledSince(fanReadStartedAt)) {
                saveFanPowerEnabledStorage(this, fanIntent)
            }
            val rpmRaw = fan.rpm
            val tempF = fan.tempF
            runOnUiThread {
                if (request != readinessRequests.get() || isFinishing || isDestroyed) return@runOnUiThread
                val rpm = when {
                    rpmRaw == null -> lastDisplayedRpm.takeIf { it >= 0 }
                    lastDisplayedRpm < 0 -> rpmRaw
                    else -> ((lastDisplayedRpm * 0.7) + (rpmRaw * 0.3)).toInt()
                }

                if (rpm != null) lastDisplayedRpm = rpm
                // For the Hardware tab's cards, which read the poll rather than run their own.
                com.elitedarkkaiser.redmagic.ui.LiveHardware.update(
                    rpm,
                    tempF?.let { TempFormat.formatDisplayTempFromF(it, useFahrenheit) },
                    fanLevel,
                    fanIntent
                )

                homeStatsRefs?.let { refs ->
                    com.elitedarkkaiser.redmagic.ui.HomeTabUi.applyTemperature(
                        refs.tempGauge,
                        tempF,
                        if (tempF != null) {
                            TempFormat.formatDisplayTempFromF(tempF, useFahrenheit)
                        } else {
                            "--"
                        }
                    )
                    com.elitedarkkaiser.redmagic.ui.HomeTabUi.applyFan(
                        refs.fanGauge, fanLevel, rpm, fanIntent
                    )
                }

                // Checked again here rather than reused from the worker thread: a write can land
                // in the gap between the read finishing and this reaching the front of the main
                // thread's queue, and it is this assignment -- not the read -- that moves the
                // control. RPM and temperature above are not gated: they are readings in their own
                // right, not a control the app is about to write back to the hardware.
                if (HardwareController.fanStateSettledSince(fanReadStartedAt)) {
                    syncFanLevel(fanLevel)

                    if (::fanPowerSwitch.isInitialized) {
                        fanPowerEnabled = fanIntent
                        setFanPowerChecked(fanIntent)
                        applyFanEnabledState(fanIntent)
                    }
                }

                applyHeroState(rooted, isPro)
                updateDeviceCompatUi(isPro, compatModelSummary, rooted)
                setGateState(rooted, isPro)

                // Set after the values above are on screen, so the overlay only starts fading
                // once there is real content behind it to fade onto.
                isInitialStatusLoad.value = false
            }
          } finally {
            // From the end of the pass, so the interval is a gap between passes rather than a
            // schedule they can fall behind. Only for the loop's own pass, and only while it is
            // still the current loop.
            if (scheduleNext) {
                statusRefreshHandler.post {
                    if (generation == statusLoopGeneration) {
                        statusRefreshHandler.postDelayed(
                            statusRefreshRunnable, statusRefreshIntervalMs.toLong()
                        )
                    }
                }
            }
          }
        }.start()
    }

    /** Re-scans device model/root state on demand (Home tab's "Recheck compatibility" button). */
    private fun recheckDeviceCompatibility() {
        homeStatsRefs?.compat?.beginCheck()
        val request = readinessRequests.incrementAndGet()
        Thread {
            val report = DeviceCapabilityScanner.scan()
            saveDeviceCapabilityReportStorage(this, report)
            val rooted = RootShell.hasRoot()
            if (rooted && report.isRedMagic10Pro) FreshInstallDefaults.initializeDeviceControls(this)
            setCachedRootAccessStorage(this, rooted)

            runOnUiThread {
                if (request != readinessRequests.get() || isFinishing || isDestroyed) return@runOnUiThread
                updateDeviceCompatUi(report.isRedMagic10Pro, deviceScanModelStorage(this), rooted)
                applyHeroState(rooted, report.isRedMagic10Pro)
                setGateState(rooted, report.isRedMagic10Pro)
            }
        }.start()
    }

    private fun updateDeviceCompatUi(isPro: Boolean, modelSummary: String, rooted: Boolean) {
        // Device and root results from one live check are applied together.
        val compat = homeStatsRefs?.compat ?: return
        compat.applyStatus(isPro, if (isPro) "RedMagic 10 Pro" else modelSummary, rooted)
    }

    /**
     * Tracks whether hardware tabs should be gated, re-applying the gate immediately if root or
     * the RedMagic 10 Pro check is lost or regained while the user is already on a non-Home tab.
     */
    private fun setGateState(rooted: Boolean, isPro: Boolean) {
        val changed = rooted != rootAvailable || isPro != proAvailable
        val rootJustGranted = rooted && (!rootCheckedThisLaunch || !rootAvailable)
        rootCheckedThisLaunch = true
        rootAvailable = rooted
        proAvailable = isPro
        if (rootJustGranted) {
            refreshCpuStats()
            refreshMemoryStats()
        }
        if (changed && currentTab != "home") switchTab(currentTab)
    }

    /** A tab's content column. The tabs share MainUiLauncher's scroller, so this one does not scroll. */
    private fun scrollTabContainer(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    /**
     * Home's Processor card, on its own poll.
     *
     * CPU load is null until two reads have happened -- it is a delta -- so the first pass after
     * launch shows "--" for usage while the rest of the card is already live.
     */
    private fun refreshCpuStats() {
        if (homeStatsRefs == null || !rootCheckedThisLaunch || !rootAvailable) return
        Thread {
            val cpu = SystemStats.readCpu()
            runOnUiThread {
                val refs = homeStatsRefs ?: return@runOnUiThread

                refs.cpuUsageValue.text = cpu.usagePercent?.let { "$it%" } ?: "--"
                // Only real readings: the first pass has no previous sample to difference against
                // and returns null, and feeding that in as a zero would draw a trough that never
                // happened.
                cpu.usagePercent?.let { refs.cpuSparkline.push(it / 100f) }
                refs.cpuDetail.text = listOfNotNull(
                    cpu.soc.takeIf { it != "Unknown" },
                    "${cpu.cores} cores",
                    cpu.arch,
                    cpu.governor
                ).joinToString(" · ")

                // Rebuilt rather than updated in place: the cluster count is fixed once the kernel
                // is up, but the first pass is what discovers it, so there is nothing to update on
                // that one.
                if (refs.cpuClusters.childCount != cpu.clusters.size) {
                    refs.cpuClusters.removeAllViews()
                    cpu.clusters.forEachIndexed { index, cluster ->
                        refs.cpuClusters.addView(
                            com.elitedarkkaiser.redmagic.ui.HomeTabUi.clusterRow(this, m3, index, cluster)
                        )
                    }
                } else {
                    cpu.clusters.forEachIndexed { index, cluster ->
                        val row = refs.cpuClusters.getChildAt(index) as? LinearLayout
                            ?: return@forEachIndexed
                        com.elitedarkkaiser.redmagic.ui.HomeTabUi.updateClusterRow(row, cluster)
                    }
                }
            }
        }.start()
    }

    /** Home's Memory card, on its own poll. */
    private fun refreshMemoryStats() {
        if (homeStatsRefs == null || !rootCheckedThisLaunch || !rootAvailable) return
        Thread {
            val memory = SystemStats.readMemory(this)
            runOnUiThread {
                val refs = homeStatsRefs ?: return@runOnUiThread

                refs.ramValue.text = "${memory.usedPercent}%"
                refs.ramBar.setPercent(memory.usedPercent)
                refs.ramDetail.text = "${SystemStats.formatBytes(memory.usedBytes)} of " +
                    "${SystemStats.formatBytes(memory.totalBytes)} used"

                refs.swapValue.text = if (memory.swapTotalBytes <= 0L) {
                    "Not configured"
                } else {
                    "${SystemStats.formatBytes(memory.swapUsedBytes)} / " +
                        "${SystemStats.formatBytes(memory.swapTotalBytes)} · " +
                        "${memory.swapUsedPercent}%"
                }
                refs.swapBar.setPercent(memory.swapUsedPercent)
            }
        }.start()
    }

    /**
     * Shows or hides Home's readings as root and device compatibility change.
     *
     * Temperature and fan speed are read from sysfs nodes that need root, and are specific to this
     * phone -- without both there is nothing behind them, so they go rather than sit there reading
     * "--". The System status card uses the same facts; it is told them by
     * [updateDeviceCompatUi] rather than here, so there is one path in.
     */
    private fun applyHeroState(rooted: Boolean, isPro: Boolean) {
        homeStatsRefs?.setAvailability?.invoke(rooted, isPro)
    }

    private fun subtleLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            m3.styleText(this, M3.Type.labelLarge, m3.onSurfaceVariant)
            setPadding(0, dp(8), 0, 0)
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

}

/** How long the content has to be still before a bar left part way is sent to one end. */
private const val BAR_SETTLE_DELAY_MS = 90L
