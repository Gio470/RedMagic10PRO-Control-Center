package com.elitedarkkaiser.redmagic

internal object MainUiStartup {

    fun applySavedHardwareState(
        applySavedFanLedStateOnLaunch: () -> Unit,
        applySavedLogoLedStateOnLaunch: () -> Unit,
        applySavedShoulderLedStateOnLaunch: () -> Unit,
        setUseFahrenheit: (Boolean) -> Unit,
        isUseFahrenheitSaved: () -> Boolean
    ) {
        // UI launch should restore UI state only.
        // Hardware writes are owned by explicit actions/services, not app open.
        applySavedFanLedStateOnLaunch()
        applySavedLogoLedStateOnLaunch()
        applySavedShoulderLedStateOnLaunch()

        setUseFahrenheit(isUseFahrenheitSaved())
    }
}

