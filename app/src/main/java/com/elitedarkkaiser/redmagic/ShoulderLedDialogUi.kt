package com.elitedarkkaiser.redmagic

import android.app.Activity
import com.elitedarkkaiser.redmagic.state.LedState
import com.elitedarkkaiser.redmagic.ui.Icons
import com.elitedarkkaiser.redmagic.ui.LedBrightnessUi
import com.elitedarkkaiser.redmagic.ui.LedZoneEditor
import com.elitedarkkaiser.redmagic.ui.M3Dialog
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneHero
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneScene

internal object ShoulderLedDialogUi {
    fun show(activity: Activity, current: LedState, onChanged: (LedState) -> Unit, onClosed: () -> Unit) {
        // The phone's triggers, lit the way they are being set here whether or not the light is switched on.
        val preview = PhoneHero.preview(activity, PhoneScene.Shot.TRIGGER, PhoneScene.Shot.TRIGGERS)
        preview?.shoulderLed(current.copy(enabled = true))
        val panel = M3Dialog.panel(activity).apply {
            addView(M3Dialog.header(activity, "Trigger LED", "Choose an animation and colour. Changes apply automatically.", Icons.LED))
            preview?.let { M3Dialog.pin(this, it.view) }
            addView(LedZoneEditor.create(activity, "Light", current, allowOff = false) { state ->
                preview?.shoulderLed(state.copy(enabled = true))
                onChanged(state)
            })
            addView(LedBrightnessUi.block(activity, LedBrightness.Zone.TRIGGERS))
        }
        M3Dialog.show(activity, M3Dialog.scroll(activity, panel)).setOnDismissListener { onClosed() }
    }
}
