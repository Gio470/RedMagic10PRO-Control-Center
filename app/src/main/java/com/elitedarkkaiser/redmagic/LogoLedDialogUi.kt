package com.elitedarkkaiser.redmagic

import android.app.Activity
import com.elitedarkkaiser.redmagic.state.LedState
import com.elitedarkkaiser.redmagic.ui.Icons
import com.elitedarkkaiser.redmagic.ui.LedBrightnessUi
import com.elitedarkkaiser.redmagic.ui.LedZoneEditor
import com.elitedarkkaiser.redmagic.ui.M3Dialog
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneHero
import com.elitedarkkaiser.redmagic.ui.phone3d.PhoneScene

internal object LogoLedDialogUi {
    fun show(activity: Activity, current: LedState, onChanged: (LedState) -> Unit, onClosed: () -> Unit) {
        // The phone's badge, lit the way it is being set here whether or not the light is switched on.
        val preview = PhoneHero.preview(activity, PhoneScene.Shot.LOGO, PhoneScene.Shot.EMBLEM)
        preview?.logoLed(current.copy(enabled = true))
        val panel = M3Dialog.panel(activity).apply {
            addView(M3Dialog.header(activity, "Logo LED", "Choose an animation and colour. Changes apply automatically.", Icons.LOGO))
            preview?.let { M3Dialog.pin(this, it.view) }
            addView(LedZoneEditor.create(activity, "Light", current, allowOff = false) { state ->
                preview?.logoLed(state.copy(enabled = true))
                onChanged(state)
            })
            addView(LedBrightnessUi.block(activity, LedBrightness.Zone.LOGO))
        }
        M3Dialog.show(activity, M3Dialog.scroll(activity, panel)).setOnDismissListener { onClosed() }
    }
}
