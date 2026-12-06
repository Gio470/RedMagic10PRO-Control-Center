package com.elitedarkkaiser.redmagic.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * The app's toast messages, in three kinds so each is felt as well as read: a success gives a
 * confirm tap and chime, an error a reject buzz and tone, and plain information neither (the tap
 * that led to it already had its own).
 *
 * Safe from any thread: off the main thread the toast is posted to it, so a root write finishing
 * on a worker can report straight from there.
 */
object UiToast {

    fun info(context: Context, message: String, long: Boolean = false) =
        show(context, message, long, feedback = null)

    fun success(context: Context, message: String) =
        show(context, message, long = false, feedback = true)

    /** Errors stay up longer: they usually say what to do next. */
    fun error(context: Context, message: String) =
        show(context, message, long = true, feedback = false)

    private fun show(context: Context, message: String, long: Boolean, feedback: Boolean?) {
        val run = Runnable {
            when (feedback) {
                true -> {
                    UiHaptics.perform(context, UiHaptics.Kind.CONFIRM)
                    UiSounds.play(context, UiSounds.Sound.SUCCESS)
                }
                false -> {
                    UiHaptics.perform(context, UiHaptics.Kind.REJECT)
                    UiSounds.play(context, UiSounds.Sound.ERROR)
                }
                null -> Unit
            }
            Toast.makeText(
                context.applicationContext ?: context,
                message,
                if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
            ).show()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) run.run()
        else Handler(Looper.getMainLooper()).post(run)
    }
}
