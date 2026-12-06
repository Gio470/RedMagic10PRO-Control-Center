package com.elitedarkkaiser.redmagic.ui

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.elitedarkkaiser.redmagic.RefreshIntervals
import com.elitedarkkaiser.redmagic.ui.backgrounds.BackgroundType
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Settings, opened from the floating button over the nav bar.
 *
 * The tab is a short grid of category cards in the Hardware and Software tabs' style, with a row of
 * chips summing up the current setup. Each card opens its category as a page of its own.
 */
object SettingsTabUi {
    data class Result(val view: LinearLayout)

    /** One card on the tab, and what goes on the page it opens. */
    private class Category(
        val title: String,
        val subtitle: String,
        val glyph: String,
        val group: String,
        val shape: CardShape,
        val tertiary: Boolean = false,
        val wide: Boolean = false,
        /** The card's live line: what the category is set to right now. */
        val status: (Context, SettingsTabDeps) -> String? = { _, _ -> null },
        val build: (page: LinearLayout, context: Context, m3: M3, deps: SettingsTabDeps) -> Unit
    )

    private class OpenPage(val category: Category, val panel: Panel)

    /** The category page each Activity has open, so a rebuild of the tab can repaint it too. */
    private val openPages = WeakHashMap<Activity, OpenPage>()

    /** Forgets the page [activity] had open, for its onDestroy (see [PageHost.detach]). */
    fun detach(activity: Activity) {
        openPages.remove(activity)
    }

    private val categories = listOf(
        Category(
            title = "Theme and color",
            subtitle = "Light or dark, accent color and pure black",
            glyph = Icons.COLOR_PALETTE,
            group = "Look",
            shape = CardShape.FLOWER,
            wide = true,
            status = { c, _ -> "${themeLabel(c)} · ${colorLabel(c)}" }
        ) { page, c, m3, deps ->
            page.addView(themeModeBlock(c, m3, deps))
            page.addView(m3.groupHeader("Color"))
            page.addView(dynamicColourRow(c, m3, deps))
            page.addView(colorPaletteRow(c, m3, deps))
            page.addView(pureBlackRow(c, m3, deps))
        },
        Category(
            title = "Bar and glass",
            subtitle = "Bottom bar style and blur",
            glyph = Icons.DOCKED_BAR,
            group = "Look",
            shape = CardShape.COOKIE_9,
            status = { c, _ ->
                val bar = if (ThemePrefs.useDockedBar(c)) "Docked bar" else "Floating bar"
                val glass = com.elitedarkkaiser.redmagic.ui.glassbar.isGlassBlurSupported() &&
                    ThemePrefs.useGlassBlur(c)
                if (glass) "$bar, glass" else bar
            }
        ) { page, c, m3, deps ->
            page.addView(m3.groupHeader("Bottom bar"))
            page.addView(dockedBarRow(c, m3, deps))
            page.addView(glassRow(c, m3, deps))
            page.addView(edgeBlurRow(c, m3, deps))
            page.addView(GlassPlaygroundUi.block(deps.activity(), m3) { deps.onGlassEffectsChanged(it) })
        },
        Category(
            title = "Background and cards",
            subtitle = "Animation, blur and card style",
            glyph = Icons.BACKGROUND,
            group = "Look",
            shape = CardShape.SOFT_BURST,
            tertiary = true,
            status = { c, _ ->
                val type = runCatching { BackgroundType.valueOf(ThemePrefs.backgroundAnimation(c)) }
                    .getOrDefault(BackgroundType.NONE)
                if (type == BackgroundType.NONE) "No animation" else "${type.displayName} animation"
            }
        ) { page, c, m3, deps ->
            page.addView(backgroundAnimationBlock(c, m3, deps))
            page.addView(m3.groupHeader("Cards"))
            page.addView(cardBlurRow(c, m3))
            page.addView(cardConnectRow(c, m3, deps))
            page.addView(cardTintRow(c, m3, deps))
        },
        Category(
            title = "Motion",
            subtitle = "Bounce and the startup animation",
            glyph = Icons.MOTION,
            group = "Feel",
            shape = CardShape.SUNNY,
            status = { c, _ ->
                val intro = if (StartupSplash.enabled(c)) "intro on" else "intro off"
                "${MotionPrefs.preset(c).label}, $intro"
            }
        ) { page, c, m3, _ ->
            page.addView(motionIntensityBlock(c, m3))
            page.addView(startupAnimationRow(c, m3))
        },
        Category(
            title = "Sounds and vibration",
            subtitle = "Interface sounds and touch vibration",
            glyph = Icons.VOLUME_UP,
            group = "Feel",
            shape = CardShape.COOKIE_12,
            tertiary = true,
            status = { c, _ ->
                val sound = if (UiSounds.enabled(c)) UiSounds.preset(c).label else "Muted"
                val touch = if (UiHaptics.enabled(c)) "vibration on" else "vibration off"
                "$sound, $touch"
            }
        ) { page, c, m3, _ ->
            soundsSection(page, c, m3)
            page.addView(m3.groupHeader("Vibration"))
            page.addView(hapticsRow(c, m3))
        },
        Category(
            title = "Units and refresh",
            subtitle = "Temperature unit and how often readings update",
            glyph = Icons.CLOCK,
            group = "App",
            shape = CardShape.PENTAGON,
            status = { c, deps ->
                val unit = if (deps.getUseFahrenheit()) "°F" else "°C"
                "$unit, status every ${RefreshIntervals.format(RefreshIntervals.status(c))}"
            }
        ) { page, c, m3, deps ->
            page.addView(m3.groupHeader("Units"))
            page.addView(temperatureUnitRow(c, m3, deps))
            page.addView(m3.groupHeader("Refresh intervals"))
            page.addView(refreshIntervalsBlock(c, m3, deps))
        },
        Category(
            title = "Setup guide",
            subtitle = "Permissions and the first-run guide",
            glyph = Icons.GUIDE,
            group = "App",
            shape = CardShape.FLOWER,
            status = { c, _ -> PermissionRows.summary(c) }
        ) { page, _, m3, deps ->
            val activity = deps.activity()
            page.addView(PermissionRows.build(activity, m3))
            page.addView(m3.groupHeader("Guide"))
            page.addView(m3.row(
                title = "Replay setup guide",
                supporting = "Welcome, disclaimer and permissions",
                glyph = Icons.GUIDE,
                onClick = {
                    (activity as? androidx.activity.ComponentActivity)?.let { FirstRunGuide.replay(it) }
                }
            ))
        },
        Category(
            title = "Diagnostics",
            subtitle = "Reports to share when something goes wrong",
            glyph = Icons.CRASH_LOG,
            group = "App",
            shape = CardShape.CLOVER,
            tertiary = true
        ) { page, c, m3, _ ->
            page.addView(m3.row(
                title = "Copy diagnostics",
                supporting = "Trigger mapping, Magic Key and hardware writes",
                glyph = Icons.WRITE_LOG,
                onClick = {
                    copyOut(c, "Redmagic Control Center diagnostics", DiagnosticsReport.build(c), "Diagnostics copied")
                }
            ))
            page.addView(m3.row(
                title = "Copy crash report",
                supporting = "The most recent crash, if any",
                glyph = Icons.CRASH_LOG,
                onClick = {
                    val report = com.elitedarkkaiser.redmagic.CrashLog.read(c)
                    copyOut(
                        c,
                        "Redmagic Control Center crash report",
                        report.ifBlank { "(no crash recorded)" },
                        if (report.isBlank()) "No crash recorded" else "Crash report copied"
                    )
                }
            ))
        },
        Category(
            title = "About and credits",
            subtitle = "Version, credits and licenses",
            glyph = Icons.INFO,
            group = "App",
            shape = CardShape.COOKIE_4,
            status = { _, _ -> "Version ${com.elitedarkkaiser.redmagic.BuildConfig.VERSION_NAME}" }
        ) { page, _, m3, deps ->
            AboutPage.build(page, deps.activity(), m3)
        }
    )

    fun create(deps: SettingsTabDeps): Result {
        val container = deps.scrollTabContainer()
        val context = container.context
        val m3 = M3(context)
        val activity = deps.activity()

        val items = categories.mapIndexed { index, category ->
            IconifyGrid.Item(
                title = category.title,
                subtitle = category.subtitle,
                glyph = category.glyph,
                group = category.group,
                order = index,
                shape = category.shape,
                tertiary = category.tertiary,
                wide = category.wide,
                status = { category.status(context, deps) },
                onClick = { open(activity, deps, category) }
            )
        }
        container.addView(IconifyGrid.build(context, items, chips = chips(context, deps)))
        m3.connectRows(container)
        m3.tintWidgets(container)

        // The tab is rebuilt when a setting changes the colours, and a page of it that is open
        // was drawn with the old ones. Posted: the rebuild runs inside that setting's own click,
        // and the page holding the control being clicked cannot be swapped out mid-dispatch.
        openPages[activity]?.takeIf { it.panel.isShowing }?.let { open ->
            Handler(Looper.getMainLooper()).post { repaint(activity, deps, open) }
        }
        return Result(view = container)
    }

    /** The tab's summary: theme, sounds and temperature unit at a glance. */
    private fun chips(context: Context, deps: SettingsTabDeps) = listOf(
        IconifyGrid.Chip(Icons.THEME_MODE) { themeLabel(context) },
        IconifyGrid.Chip(Icons.VOLUME_UP) {
            if (UiSounds.enabled(context)) UiSounds.preset(context).label else "Muted"
        },
        IconifyGrid.Chip(Icons.TEMPERATURE) { if (deps.getUseFahrenheit()) "°F" else "°C" }
    )

    private fun themeLabel(context: Context) = when (ThemePrefs.themeMode(context)) {
        ThemePrefs.MODE_LIGHT -> "Light"
        ThemePrefs.MODE_DARK -> "Dark"
        else -> "System"
    }

    private fun colorLabel(context: Context): String {
        val dynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ThemePrefs.useDynamicColor(context)
        return when {
            dynamic -> "dynamic color"
            else -> ThemePrefs.customPrimaryColor(context)?.let { ColorPaletteDialog.hex(it) } ?: "default color"
        }
    }

    private fun open(activity: Activity, deps: SettingsTabDeps, category: Category) {
        track(activity, category, M3Dialog.show(activity, page(activity, deps, category)))
    }

    private fun repaint(activity: Activity, deps: SettingsTabDeps, open: OpenPage) {
        if (openPages[activity] !== open || !open.panel.isShowing) return
        val panel = PageHost.replace(activity, open.panel, page(activity, deps, open.category)) ?: return
        track(activity, open.category, panel)
    }

    private fun track(activity: Activity, category: Category, panel: Panel) {
        val open = OpenPage(category, panel)
        openPages[activity] = open
        panel.setOnDismissListener { if (openPages[activity] === open) openPages.remove(activity) }
    }

    private fun page(activity: Activity, deps: SettingsTabDeps, category: Category): View {
        val m3 = M3(activity)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            // Lifted into the page's own title by PageHost.
            addView(M3Dialog.header(activity, category.title, glyph = category.glyph))
            category.build(this, activity, m3, deps)
        }
        m3.connectRows(content)
        m3.tintWidgets(content)
        return M3Dialog.panel(activity).apply {
            addView(M3Dialog.scroll(activity, content), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ))
        }
    }

    /**
     * One block for all three intervals. They are the same kind of setting read the same way, and
     * as separate cards they took a lot of room for something most people set once.
     */
    private fun refreshIntervalsBlock(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout =
        m3.block().apply {
            intervalSection(
                this, context, m3,
                label = "Hardware status",
                glyph = Icons.FAN,
                supporting = "Temperature, fan speed and root status",
                first = true,
                current = { RefreshIntervals.status(context) },
                onChanged = { ms ->
                    RefreshIntervals.setStatus(context, ms)
                    deps.onRefreshIntervalsChanged()
                }
            )
            intervalSection(
                this, context, m3,
                label = "Processor",
                glyph = Icons.PROCESSES,
                supporting = "Processor card on Home",
                first = false,
                current = { RefreshIntervals.cpu(context) },
                onChanged = { ms ->
                    RefreshIntervals.setCpu(context, ms)
                    deps.onRefreshIntervalsChanged()
                }
            )
            intervalSection(
                this, context, m3,
                label = "Memory",
                glyph = Icons.MEMORY,
                supporting = "Memory card on Home",
                first = false,
                current = { RefreshIntervals.memory(context) },
                onChanged = { ms ->
                    RefreshIntervals.setMemory(context, ms)
                    deps.onRefreshIntervalsChanged()
                }
            )
        }

    private fun copyOut(context: Context, label: String, text: String, toast: String) {
        val clipboard =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
        UiToast.success(context, toast)
    }

    /**
     * The one switch for every interface vibration. Not the Hardware tab's Haptics, which drive
     * the trigger actuator: these are Android's own touch feedback, so the row says so.
     */
    private fun hapticsRow(context: Context, m3: M3): LinearLayout {
        val switch = MaterialSwitch(context).apply {
            isChecked = UiHaptics.enabled(context)
            // Turning it on is felt at once: the switch's own toggle vibration fires after this.
            setOnCheckedChangeListener { _, checked -> UiHaptics.setEnabled(context, checked) }
        }
        return m3.row(
            title = "Touch vibration",
            supporting = "Light vibration for taps, switches, sliders and tabs. Needs Android's " +
                "touch feedback on.",
            glyph = Icons.HAPTICS,
            trailing = switch,
            onClick = { switch.toggle() }
        )
    }

    /**
     * The one switch for every interface sound, and the style picker under it. Turning it on is
     * heard at once -- the switch-on sound plays after this listener has enabled sounds -- so it is
     * clear straight away whether the media volume is loud enough to hear them.
     */
    private fun soundsSection(page: LinearLayout, context: Context, m3: M3) {
        // The eight presets. Picking one plays its success sound once it has loaded, so each style
        // can be heard before settling on it. Dimmed while sounds are off, since none would play.
        val styles = ChoiceGroup(context,
            UiSounds.Preset.entries.map { Choice(it.label, it) },
            UiSounds.preset(context)
        ) { UiSounds.setPreset(context, it) }
        styles.isEnabled = UiSounds.enabled(context)

        val switch = MaterialSwitch(context).apply {
            isChecked = UiSounds.enabled(context)
            setOnCheckedChangeListener { _, checked ->
                UiSounds.setEnabled(context, checked)
                styles.isEnabled = checked
            }
        }
        page.addView(m3.row(
            title = "Interface sounds",
            supporting = "Play sounds for taps, switches, sliders and tabs. Follows media volume.",
            glyph = Icons.VOLUME_UP,
            trailing = switch,
            onClick = { switch.toggle() }
        ))
        page.addView(m3.block("Sound style", Icons.COLOR_PALETTE).apply {
            addView(styles.view)
            addView(TextView(context).apply {
                text = "Tap a style to hear it."
                m3.styleText(this, M3.Type.bodySmall, m3.onSurfaceVariant)
                setPadding(0, m3.dp(M3.Space.xs), 0, 0)
            })
        })
    }

    /**
     * One period slider inside a shared block: its label and live value on a row, the slider under
     * it. Stepped in half seconds so the half-second floor is reachable exactly rather than only
     * approached.
     *
     * Appends into [parent] rather than returning a card of its own. Three cards for three
     * variations of one setting was three times the frame for no more information.
     */
    private fun intervalSection(
        parent: LinearLayout,
        context: Context,
        m3: M3,
        label: String,
        glyph: String,
        supporting: String,
        first: Boolean,
        current: () -> Int,
        onChanged: (Int) -> Unit
    ) {
        val value = TextView(context).apply {
            m3.styleText(this, M3.Type.labelLarge, m3.onSurface)
            text = RefreshIntervals.format(current())
        }

        parent.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, if (first) 0 else m3.dp(M3.Space.lg), 0, 0)
            addView(m3.iconChip(glyph), LinearLayout.LayoutParams(
                m3.dp(M3.Metrics.iconBox), m3.dp(M3.Metrics.iconBox)
            ).apply { marginEnd = m3.dp(M3.Metrics.listInset) })
            addView(TextView(context).apply {
                text = label
                m3.styleText(this, M3.Type.titleSmall, m3.onSurfaceVariant)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(value)
        })

        parent.addView(TextView(context).apply {
            text = supporting
            m3.styleText(this, M3.Type.bodySmall, m3.onSurfaceVariant)
            setPadding(0, m3.dp(4), 0, 0)
        })

        val slider = ComposeSlider(
            context = context,
            initialValue = current().toFloat(),
            initialValueRange = RefreshIntervals.MIN_MS.toFloat()..RefreshIntervals.MAX_MS.toFloat(),
            initialSteps = (RefreshIntervals.MAX_MS - RefreshIntervals.MIN_MS) /
                RefreshIntervals.STEP_MS - 1,
            onValueChange = { raw ->
                val ms = (Math.round(raw / RefreshIntervals.STEP_MS.toFloat()) *
                    RefreshIntervals.STEP_MS)
                    .coerceIn(RefreshIntervals.MIN_MS, RefreshIntervals.MAX_MS)
                value.text = RefreshIntervals.format(ms)
                onChanged(ms)
            }
        )
        parent.addView(slider.view, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = m3.dp(4) })
    }

    private fun themeModeBlock(
        context: Context,
        m3: M3,
        deps: SettingsTabDeps
    ): LinearLayout = m3.block("Theme mode", Icons.THEME_MODE).apply {
        val modes = listOf(ThemePrefs.MODE_SYSTEM, ThemePrefs.MODE_LIGHT, ThemePrefs.MODE_DARK)
        val choices = listOf(
            Choice("System", ThemePrefs.MODE_SYSTEM, Icons.THEME_MODE),
            Choice("Light", ThemePrefs.MODE_LIGHT, Icons.SUN),
            Choice("Dark", ThemePrefs.MODE_DARK, Icons.MOON)
        )
        val current = ThemePrefs.themeMode(context).takeIf { it in modes } ?: ThemePrefs.MODE_SYSTEM
        addView(ChoiceGroup(context, choices, current) { mode ->
            if (ThemePrefs.themeMode(context) == mode) return@ChoiceGroup
            ThemePrefs.setThemeMode(context, mode)
            // Let the spring play before the theme restart redraws the screen.
            postDelayed({ deps.restartForTheme() }, 380)
        }.view)

        addView(TextView(context).apply {
            text = "System uses your phone's light or dark setting."
            m3.styleText(this, M3.Type.bodySmall, m3.onSurfaceVariant)
            setPadding(0, m3.dp(M3.Space.xs), 0, 0)
        })
    }

    private fun dynamicColourRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val switch = MaterialSwitch(context).apply {
            isChecked = supported && ThemePrefs.useDynamicColor(context)
            isEnabled = supported
            setOnCheckedChangeListener { _, checked ->
                ThemePrefs.setUseDynamicColor(context, checked)
                deps.onPaletteChanged()
            }
        }
        return m3.row(
            title = "Dynamic Color",
            supporting = if (supported) {
                "Select colors dynamically"
            } else {
                "Needs Android 12 or newer."
            },
            glyph = Icons.DYNAMIC_COLOR,
            trailing = switch,
            onClick = if (supported) ({ switch.toggle() }) else null
        ).apply { alpha = if (supported) 1f else M3.Metrics.disabledAlpha }
    }

    /**
     * Which bottom bar to use. Ported alongside the bar itself from Gio470/Bus-tracker's
     * AxManager, and live: the bar is Compose state, so this swaps without rebuilding anything.
     */
    private fun dockedBarRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        val switch = MaterialSwitch(context).apply {
            isChecked = ThemePrefs.useDockedBar(context)
            setOnCheckedChangeListener { _, checked ->
                ThemePrefs.setUseDockedBar(context, checked)
                deps.onBarStyleChanged(checked)
            }
        }
        return m3.row(
            title = "Docked navigation bar",
            supporting = "Full-width bar with a Settings tab",
            glyph = Icons.DOCKED_BAR,
            trailing = switch,
            onClick = { switch.toggle() }
        )
    }

    /**
     * The seed the palette is generated from, when the wallpaper is not providing one.
     *
     * Disabled while dynamic colour is on rather than hidden, and says why: the two set the same
     * thing from different sources, and a row that silently did nothing would be worse than one
     * that explains it is not the one in charge. Ported from Gio470/Bus-tracker's Appearance
     * screen, which pairs the same two settings the same way.
     */
    private fun colorPaletteRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        // No Android version gate any more: the palette is generated in process, so a picked
        // colour works wherever the app runs. Only the *dynamic* source needs the system, because
        // only the system knows the wallpaper.
        val dynamicOn = ThemePrefs.useDynamicColor(context)
        val enabled = !dynamicOn
        val picked = ThemePrefs.customPrimaryColor(context)

        // The colour actually in force: what was picked, or -- with nothing picked -- whatever the
        // theme resolved to, so the swatch is never showing a colour the app is not using.
        val shown = picked ?: m3.primary
        val swatch = View(context).apply {
            background = m3.surfaceShape(shown, M3.Shape.full, m3.outlineVariant)
            layoutParams = LinearLayout.LayoutParams(m3.dp(M3.Space.lg), m3.dp(M3.Space.lg))
        }

        return m3.row(
            title = "Color Palette",
            supporting = when {
                dynamicOn -> "Overridden by Dynamic Color"
                picked == null -> "Customize primary color"
                else -> "Customize primary color · ${ColorPaletteDialog.hex(shown)}"
            },
            glyph = Icons.COLOR_PALETTE,
            trailing = swatch,
            onClick = if (!enabled) null else {
                {
                    ColorPaletteDialog.show(deps.activity(), picked) { chosen ->
                        ThemePrefs.setCustomPrimaryColor(context, chosen)
                        deps.onPaletteChanged()
                    }
                }
            }
        ).apply { alpha = if (enabled) 1f else M3.Metrics.disabledAlpha }
    }

    /**
     * True black replaces the whole dark tonal ladder with near-black steps (see M3.pureBlackActive)
     * -- meaningless against a light scheme, which has no black step to reach for, so the row is
     * dimmed and disabled there rather than hidden (it still remembers the choice for next time
     * the theme goes dark).
     */
    private fun pureBlackRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        val isDark = !MaterialColors.isColorLight(m3.surface)
        val switch = MaterialSwitch(context).apply {
            isChecked = ThemePrefs.usePureBlack(context)
            isEnabled = isDark
            setOnCheckedChangeListener { _, checked ->
                ThemePrefs.setUsePureBlack(context, checked)
                deps.onPureBlackChanged()
            }
        }
        return m3.row(
            title = "Pure black",
            supporting = if (isDark) {
                "Use black backgrounds in dark mode."
            } else {
                "Needs dark mode to be active."
            },
            glyph = Icons.PURE_BLACK,
            trailing = switch,
            onClick = if (isDark) ({ switch.toggle() }) else null
        ).apply { alpha = if (isDark) 1f else M3.Metrics.disabledAlpha }
    }

    /**
     * Ported from MorpheApp/morphe-manager: an animated backdrop drawn behind the whole app,
     * showing through the gaps between rows and cards. Picked from a chip grid (too many options
     * for the theme mode row's single 3-across line) rather than a dialog, matching the rest of
     * this card's inline pickers.
     */
    private fun backgroundAnimationBlock(
        context: Context,
        m3: M3,
        deps: SettingsTabDeps
    ): LinearLayout = m3.block("Background animation", Icons.BACKGROUND).apply {
        // NONE first (the "off" state) and RANDOM last; everything else keeps BackgroundType's
        // own declaration order.
        val options = listOf(BackgroundType.NONE) +
            BackgroundType.entries.filter { it != BackgroundType.NONE && it != BackgroundType.RANDOM } +
            listOf(BackgroundType.RANDOM)

        val current = runCatching { BackgroundType.valueOf(ThemePrefs.backgroundAnimation(context)) }
            .getOrDefault(BackgroundType.NONE)

        addView(BackgroundPicker(context, options, current) { type ->
            if (ThemePrefs.backgroundAnimation(context) == type.name) return@BackgroundPicker
            ThemePrefs.setBackgroundAnimation(context, type.name)
            deps.onBackgroundAnimationChanged(type)
        }.view)

        addView(TextView(context).apply {
            text = "Shown behind the cards."
            m3.styleText(this, M3.Type.bodySmall, m3.onSurfaceVariant)
            setPadding(0, m3.dp(M3.Space.xs), 0, 0)
        })
    }

    /**
     * Motion intensity, after YukiSU's: how springy every card and button press is. Applies from
     * the next touch, so there is nothing to restart. See [MotionPrefs].
     */
    private fun motionIntensityBlock(context: Context, m3: M3): LinearLayout =
        m3.block("Motion intensity", Icons.MOTION).apply {
            val glyphs = mapOf(
                MotionPrefs.Preset.OFF to Icons.MINUS,
                MotionPrefs.Preset.SOFT to Icons.FEATHER,
                MotionPrefs.Preset.Q_BOUNCY to Icons.BOUNCE
            )
            addView(ChoiceGroup(context,
                MotionPrefs.Preset.entries.map { Choice(it.label, it, glyphs[it]) },
                MotionPrefs.preset(context)
            ) { MotionPrefs.setPreset(context, it) }.view)
            addView(TextView(context).apply {
                text = "How much cards, buttons and pages bounce. Turned off when Android's " +
                    "Remove animations setting is on."
                m3.styleText(this, M3.Type.bodySmall, m3.onSurfaceVariant)
                setPadding(0, m3.dp(M3.Space.xs), 0, 0)
            })
        }

    /** A normalized blur slider; the shared background is blurred up to a 32dp radius. */
    private fun cardBlurRow(context: Context, m3: M3): LinearLayout {
        val emphasised = M3.TypeStyle(12f, 16f, 0.5f, true, weight = 700)
        val value = TextView(context).apply {
            m3.styleText(this, emphasised, m3.onSurface)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = paint.measureText("100%").toInt() + 1
            text = if (CardStyle.blurSupported) "${(CardStyle.blur * 100).roundToInt()}%" else "Off"
        }
        val slider = KeyPointSliderView(
            context,
            initialValue = if (CardStyle.blurSupported) CardStyle.blur else 0f,
            keyPoints = listOf(0.25f, 0.5f, 0.75f),
            onValueChange = { v ->
                value.text = "${(v * 100).roundToInt()}%"
                CardStyle.setBlur(context, v)
            },
            onValueChangeFinished = { v -> CardStyle.setBlur(context, v) }
        )
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = "Card blur"
                // Compose's titleMedium as ReSukiSU uses it: 16sp medium.
                m3.styleText(this, M3.TypeStyle(16f, 24f, 0.15f, true), m3.onSurface)
            })
            addView(slider.view, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, m3.dp(48)
            ))
            slider.view.visibility = if (CardStyle.blurSupported) View.VISIBLE else View.GONE
            addView(TextView(context).apply {
                text = if (CardStyle.blurSupported) {
                    "Blur the background behind cards. 0% means solid cards."
                } else {
                    "Card blur needs Android 12 or newer."
                }
                m3.styleText(this, M3.Type.bodySmall, m3.onSurfaceVariant)
            })
        }
        return m3.asRow(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(m3.dp(16), m3.dp(12), m3.dp(16), m3.dp(4))
            background = m3.cardShape(m3.rowSurface, M3.Metrics.groupCorner)
            addView(m3.iconChip(Icons.OPACITY), LinearLayout.LayoutParams(m3.dp(M3.Metrics.iconBox), m3.dp(M3.Metrics.iconBox)))
            addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = m3.dp(16) })
            addView(value, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = m3.dp(16) })
        })
    }

    /**
     * "Connect cards": joins each group of rows into one continuous card (M3.connectRows keys on
     * [CardStyle.connected]). Only the card shapes change -- it does not touch the background.
     * Rebuilds the tabs so the new grouping takes effect across the app at once.
     */
    private fun cardConnectRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        val switch = MaterialSwitch(context).apply {
            isChecked = CardStyle.connectedEnabled(context)
            setOnCheckedChangeListener { _, checked ->
                CardStyle.setConnected(context, checked)
                // Groups are joined into one card (or split back) as they are built, so the tabs
                // are rebuilt to pick it up. Posted rather than run in-line: this switch's own
                // click is still unwinding through CompoundButton's animation and accessibility
                // handling, and rebuilding its own tab out from under that -- removing this very
                // switch from the tree mid-dispatch -- would crash. One post lands after that
                // unwinds; the view's own Handler, so it is dropped harmlessly if the tab is gone.
                post { runCatching { deps.onPureBlackChanged() } }
            }
        }
        return m3.row(
            title = "Connect cards",
            supporting = "Show each group of settings as one card.",
            glyph = Icons.APP_LIST,
            trailing = switch,
            onClick = { switch.toggle() }
        )
    }

    /**
     * Gives every card the accent-tinted blur Home's live cards have. The Hardware and Software
     * cards keep their own colours, which show whether each feature is on.
     */
    private fun cardTintRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        val switch = MaterialSwitch(context).apply {
            isChecked = CardStyle.tinted
            setOnCheckedChangeListener { _, checked ->
                CardStyle.setTinted(context, checked)
                // Rebuilt after this click unwinds, as with Connect cards.
                post { runCatching { deps.onPureBlackChanged() } }
            }
        }
        return m3.row(
            title = "Colour every card",
            supporting = "Tint all cards like Memory and Processor. Hardware and Software cards " +
                "keep their on and off colours.",
            glyph = Icons.COLOR_PALETTE,
            trailing = switch,
            onClick = { switch.toggle() }
        )
    }

    private fun glassRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        val supported = com.elitedarkkaiser.redmagic.ui.glassbar.isGlassBlurSupported()
        val switch = MaterialSwitch(context).apply {
            isChecked = supported && ThemePrefs.useGlassBlur(context)
            isEnabled = supported
            setOnCheckedChangeListener { _, checked ->
                ThemePrefs.setUseGlassBlur(context, checked)
                deps.onGlassBlurChanged(checked)
            }
        }
        return m3.row(
            title = "Liquid glass bottom bar",
            supporting = if (supported) {
                "Blur what's behind the bottom bar and Settings button."
            } else {
                "Needs Android 13 or newer."
            },
            glyph = Icons.BLUR,
            trailing = switch,
            onClick = if (supported) ({ switch.toggle() }) else null
        ).apply { alpha = if (supported) 1f else M3.Metrics.disabledAlpha }
    }

    private fun startupAnimationRow(context: Context, m3: M3): LinearLayout {
        val switch = MaterialSwitch(context).apply {
            isChecked = StartupSplash.enabled(context)
            setOnCheckedChangeListener { _, checked ->
                StartupSplash.setEnabled(context, checked)
                // Nothing on screen changes until the next launch, so say when it will show.
                UiToast.info(context,
                    if (checked) "The intro plays the next time the app opens" else "Startup animation off")
            }
        }
        return m3.row(
            title = "Startup animation",
            supporting = "Play the logo intro when the app opens. Tap to skip.",
            glyph = Icons.MOTION,
            trailing = switch,
            onClick = { switch.toggle() }
        )
    }

    /** Essentials' top and bottom edge blur. Falls back to a fade where blur isn't available. */
    private fun edgeBlurRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        val switch = MaterialSwitch(context).apply {
            isChecked = ThemePrefs.useEdgeBlur(context)
            setOnCheckedChangeListener { _, checked ->
                ThemePrefs.setUseEdgeBlur(context, checked)
                deps.onEdgeBlurChanged(checked)
            }
        }
        return m3.row(
            title = "Edge blur",
            supporting = "Blur content under the top edge and the bottom bar.",
            glyph = Icons.BLUR,
            trailing = switch,
            onClick = { switch.toggle() }
        )
    }

    /**
     * The one row moved here from the Cooling tab: that switch there now controls the fan itself,
     * so where the temperature unit is chosen had to move too rather than disappear.
     */
    private fun temperatureUnitRow(context: Context, m3: M3, deps: SettingsTabDeps): LinearLayout {
        val switch = MaterialSwitch(context).apply {
            isChecked = deps.getUseFahrenheit()
            setOnCheckedChangeListener { _, checked ->
                deps.setUseFahrenheit(checked)
                deps.saveUseFahrenheit(checked)
                deps.refreshStatus()
            }
        }
        return m3.row(
            title = "Use Fahrenheit",
            supporting = "Off uses Celsius.",
            glyph = Icons.FAHRENHEIT,
            trailing = switch,
            onClick = { switch.toggle() }
        )
    }
}

