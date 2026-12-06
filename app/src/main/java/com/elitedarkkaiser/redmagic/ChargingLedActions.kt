package com.elitedarkkaiser.redmagic

import com.elitedarkkaiser.redmagic.state.LedState
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneHero
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneScene

object ChargingLedActions {

    internal fun editor(activity: android.app.Activity): android.widget.LinearLayout {
        val content = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
        fun read(enabled: String, effect: String, colour: String, default: Int, look: String = "steady") =
            ChargingLedState.readProfile(activity, enabled, effect, colour, false, look, default)
                .let { LedState(it.enabled, it.effect, it.color) }
        var fan = read(ChargingLedState.FAN_ENABLED_KEY, ChargingLedState.FAN_EFFECT_KEY, ChargingLedState.FAN_COLOR_KEY, 5)
        var logo = read(ChargingLedState.LOGO_ENABLED_KEY, ChargingLedState.LOGO_EFFECT_KEY, ChargingLedState.LOGO_COLOR_KEY, 1)
        var triggers = read(ChargingLedState.SHOULDER_ENABLED_KEY, ChargingLedState.SHOULDER_EFFECT_KEY,
            ChargingLedState.SHOULDER_COLOR_KEY, 8, "breathe")
        val preview = LedPreview.bind(content, { ChargingLedState.isEnabled(activity) }) {
            mapOf(LiveLedPreview.Zone.FAN to fan, LiveLedPreview.Zone.LOGO to logo, LiveLedPreview.Zone.SHOULDER to triggers)
        }
        // The phone lit as it will be while charging, kept in sight over the page.
        val phone = PhoneHero.profile(activity)
            ?.also { com.elitedarkkaiser.redmagic.ui.M3Dialog.pin(content, it.view) }
        phone?.show(fan, logo, triggers)
        fun save(enabled: String, effect: String, colour: String, state: LedState, changed: PhoneScene.Shot) {
            ChargingLedState.saveProfile(activity, enabled, effect, colour, state.enabled, state.effect, state.color)
            preview()
            phone?.show(fan, logo, triggers, changed)
            if (ChargingLedState.isEnabled(activity)) HardwareServiceActions.startChargingMode(activity)
        }
        content.addView(com.elitedarkkaiser.redmagic.ui.M3Dialog.body(activity,
            "Lights while plugged in. Charging takes priority over call and game lighting. Changes are saved automatically."))
        content.addView(com.elitedarkkaiser.redmagic.ui.LedZoneEditor.create(activity, "Fan LED", fan, fan = true) {
            fan = it
            save(ChargingLedState.FAN_ENABLED_KEY, ChargingLedState.FAN_EFFECT_KEY, ChargingLedState.FAN_COLOR_KEY, it,
                PhoneScene.Shot.FAN)
        })
        content.addView(com.elitedarkkaiser.redmagic.ui.LedZoneEditor.create(activity, "Logo LED", logo) {
            logo = it
            save(ChargingLedState.LOGO_ENABLED_KEY, ChargingLedState.LOGO_EFFECT_KEY, ChargingLedState.LOGO_COLOR_KEY, it,
                PhoneScene.Shot.LOGO)
        })
        content.addView(com.elitedarkkaiser.redmagic.ui.LedZoneEditor.create(activity, "Trigger LED", triggers) {
            triggers = it
            save(ChargingLedState.SHOULDER_ENABLED_KEY, ChargingLedState.SHOULDER_EFFECT_KEY,
                ChargingLedState.SHOULDER_COLOR_KEY, it, PhoneScene.Shot.TRIGGER)
        })
        return content
    }
}
