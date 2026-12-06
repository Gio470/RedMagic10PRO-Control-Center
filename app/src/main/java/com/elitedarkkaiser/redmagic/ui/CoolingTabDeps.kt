package com.elitedarkkaiser.redmagic.ui

import android.widget.LinearLayout
import android.widget.TextView

data class CoolingTabDeps(
    val scrollTabContainer: () -> LinearLayout,
    val subtleLabel: (String) -> TextView,

    val getSelectedCurve: () -> String,
    val setSelectedCurve: (String) -> Unit,
    val setSelectedCurveSaved: (String) -> Unit,

    val getAutoFanCurveEnabled: () -> Boolean,
    val setAutoFanCurveEnabled: (Boolean) -> Unit,
    val setAutoFanEnabledSaved: (Boolean) -> Unit,

    /** The master fan power switch next to the temperature hero — separate from the per-level
     *  on/off HardwareController.setFanLevel(0) already does, this is the whole card's own switch. */
    val getFanPowerEnabled: () -> Boolean,
    val setFanPowerEnabled: (Boolean) -> Unit,
    val saveFanPowerEnabled: (Boolean) -> Unit,

    val startAutoFanService: () -> Unit,
    val stopAutoFanService: () -> Unit,
    val refreshStatus: () -> Unit,
    val updateManualCurveUiState: () -> Unit
)
