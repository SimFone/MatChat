package org.matchat.core.ui.touch

import android.content.Context
import android.content.pm.PackageManager

/**
 * Whether this phone has a touchscreen. MatChat is built for keypad phones,
 * which report none; touchscreen phones get a few extra affordances on top of
 * the unchanged key-driven UI (UX-SPEC §1, "Touchscreen phones"): the system
 * navigation bar stays visible, targets are at least 48 dp, and the window
 * resizes for the on-screen keyboard.
 */
object Touchscreen {
    fun isPresent(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
}
