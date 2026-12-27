package de.autoknigge.androidumzug

import android.app.Activity
import android.view.View
import android.widget.LinearLayout

/** Basis für alle Unterbildschirme: setzt unter jeden Inhalt den Werbebanner (einmal je Bildschirm, auch wenn der Inhalt neu aufgebaut wird). */
open class AdActivity : Activity() {
    private var adBox: LinearLayout? = null
    private var adView: com.google.android.gms.ads.AdView? = null

    override fun setContentView(view: View) {
        val old = view.parent as? android.view.ViewGroup
        old?.removeView(view)
        val box = adBox ?: LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG_BOTTOM)
        }.also { adBox = it; adView = Ads.subBanner(this, it) }
        (box.parent as? android.view.ViewGroup)?.removeView(box)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(view, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
            addView(box, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
            // Die untere Systemleiste übernimmt der Banner-Bereich; der Inhalt bekommt sie nicht noch einmal.
            @Suppress("DEPRECATION")
            setOnApplyWindowInsetsListener { _, i ->
                box.setPadding(0, 0, 0, i.systemWindowInsetBottom)
                i.replaceSystemWindowInsets(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, 0)
            }
        }
        super.setContentView(root)
    }

    override fun onDestroy() {
        super.onDestroy()
        adView?.destroy(); adView = null
    }
}
