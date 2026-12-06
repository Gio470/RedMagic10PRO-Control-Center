package com.elitedarkkaiser.redmagic

import com.elitedarkkaiser.redmagic.ui.UiToast

/** The Magic Key's actions, through RedMagicOS's own slider setting. */
object MagicKeyActions {
    fun readModeLabel(@Suppress("UNUSED_PARAMETER") context: android.content.Context): String {
        val raw = RootShell.execForOutput("settings get system fourth_physical_key_function_value")?.trim().orEmpty()
        return when (raw) {
            "1" -> "Camera"
            "2" -> "GameSpace"
            "3" -> "Sound Mode"
            "4" -> "Flashlight"
            "5" -> "Voice Recorder"
            "16" -> "Launch App"
            "0" -> "Disabled"
            else -> "Unknown"
        }
    }

    fun resolveAppLabel(context: android.content.Context, pkg: String?): String {
        if (pkg.isNullOrBlank()) return "Choose App"
        return try {
            val appInfo = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Throwable) {
            pkg
        }
    }

    /** Writes the stock action a label names. False for a label with no stock action. */
    private fun applyStock(label: String): Boolean = when (label) {
        "Camera" -> HardwareController.setSliderOpenCamera()
        "GameSpace" -> HardwareController.setSliderOpenGameSpace()
        "Sound Mode" -> HardwareController.setSliderSoundMode()
        "Flashlight" -> HardwareController.setSliderFlashlight()
        "Voice Recorder" -> HardwareController.setSliderVoiceRecorder()
        else -> false
    }

    fun applyMode(
        activity: android.app.Activity,
        label: String,
        statusLabel: android.widget.TextView,
        sliderButton: android.widget.Button? = null,
        refreshStatus: () -> Unit
    ) {
        val ok = applyStock(label)
        if (ok) {
            saveMagicKeyAppPackageStorage(activity, null)
            sliderButton?.text = "MAGIC KEY APP: Choose App"
            statusLabel.text = "Current: $label"
            refreshStatus()
            UiToast.success(activity, "Magic Key set to $label")
        } else {
            UiToast.error(activity, "Failed to set Magic Key to $label")
        }
    }

    fun applyLaunchAppMode(
        activity: android.app.Activity,
        pkg: String,
        label: String,
        statusLabel: android.widget.TextView,
        sliderButton: android.widget.Button,
        refreshStatus: () -> Unit
    ) {
        val ok = HardwareController.setSliderLaunchApp(pkg)
        if (ok) {
            saveMagicKeyAppPackageStorage(activity, pkg)
            sliderButton.text = "MAGIC KEY APP: $label"
            statusLabel.text = "Current: Launch App"
            refreshStatus()
            UiToast.success(activity, "Magic Key set to launch $label")
        } else {
            UiToast.error(activity, "Failed to set Magic Key app")
        }
    }

    fun disableMode(
        activity: android.app.Activity,
        statusLabel: android.widget.TextView,
        sliderButton: android.widget.Button? = null,
        refreshStatus: () -> Unit
    ) {
        val ok = HardwareController.disableSliderSystemHandling()
        if (ok) {
            saveMagicKeyAppPackageStorage(activity, null)
            sliderButton?.text = "MAGIC KEY APP: Choose App"
            statusLabel.text = "Current: Disabled"
            refreshStatus()
            UiToast.info(activity, "Magic Key disabled")
        } else {
            UiToast.error(activity, "Failed to disable Magic Key")
        }
    }
}
