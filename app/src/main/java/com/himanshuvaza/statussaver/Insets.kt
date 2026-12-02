package com.himanshuvaza.statussaver

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Edge-to-edge support (enforced from Android 15 when targeting API 35+): adds the status-bar,
 * navigation-bar and display-cutout sizes to this view's own XML padding, so content is never
 * hidden behind the system bars. Insets are passed on unconsumed so child views can use them too.
 */
fun View.padForSystemBars(top: Boolean = false, bottom: Boolean = false, horizontal: Boolean = true) {
    val baseLeft = paddingLeft
    val baseTop = paddingTop
    val baseRight = paddingRight
    val baseBottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        view.setPadding(
            baseLeft + if (horizontal) bars.left else 0,
            baseTop + if (top) bars.top else 0,
            baseRight + if (horizontal) bars.right else 0,
            baseBottom + if (bottom) bars.bottom else 0,
        )
        insets
    }
}
