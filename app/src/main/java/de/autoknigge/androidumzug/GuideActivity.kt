package de.autoknigge.androidumzug

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView

class GuideActivity : Activity() {
    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(24))
        }
        fun add(v: android.view.View, top: Int) =
            box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })

        add(Ui.header(this, "So ziehst du um", "Schritt für Schritt aufs neue Handy", Ui.TILE_MOSS), 0)
        for ((title, text) in Anleitung.abschnitte) {
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@GuideActivity, title, 16f, Ui.GOLD, true))
                addView(Ui.text(this@GuideActivity, text, 14f, Ui.INK, false))
            }
            Ui.panel(this, panel)
            add(panel, 10)
        }
        add(Ui.button(this, "Zurück", true) { finish() }, 14)
        window.decorView.setBackgroundColor(Ui.BG_TOP)
        setContentView(ScrollView(this).apply {
            background = Ui.gradient()
            addView(box)
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        })
    }
}
