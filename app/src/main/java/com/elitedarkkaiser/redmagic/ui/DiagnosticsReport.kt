package com.elitedarkkaiser.redmagic.ui

import android.content.Context
import android.os.Build
import com.elitedarkkaiser.redmagic.BuildConfig
import com.elitedarkkaiser.redmagic.HardwareController
import com.elitedarkkaiser.redmagic.MasterSwitches
import com.elitedarkkaiser.redmagic.gametrigger.GameTrigger
import com.elitedarkkaiser.redmagic.gametrigger.TriggerSetup

/** Everything Settings › Diagnostics copies, in one plain-text report. */
internal object DiagnosticsReport {
    fun build(context: Context): String {
        val trigger = TriggerSetup.state(context)
        return buildString {
            appendLine("Redmagic Control Center ${BuildConfig.VERSION_NAME}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Firmware: ${Build.DISPLAY}")

            section("Game trigger mapping")
            appendLine("Permissions: ${TriggerSetup.lastMessage}; overlay=${trigger.overlay}; " +
                "accessibility=${trigger.accessibility}")
            appendLine(GameTrigger.diagnostics(context))

            section("Magic Key")
            appendLine("Last action: ${MasterSwitches.lastMagicKeyMode(context)}")

            section("Hardware writes")
            append(HardwareController.writeLogSnapshot())
        }
    }

    private fun StringBuilder.section(title: String) {
        appendLine()
        appendLine("== $title ==")
    }
}
