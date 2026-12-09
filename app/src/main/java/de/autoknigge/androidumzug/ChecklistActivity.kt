package de.autoknigge.androidumzug

import android.app.Activity
import android.os.Bundle
import android.widget.CheckBox
import android.widget.LinearLayout

class ChecklistActivity : Activity() {
    private val punkte = listOf(
        "Authenticator- / 2FA-Apps umgezogen",
        "Banking- und TAN-Apps freigeschaltet",
        "ELSTER (ElsterSecure neu verknüpft, Zertifikatsdatei gesichert)",
        "Krankenversicherung und Versicherungs-Apps",
        "eSIM / SIM mit dem Anbieter geklärt",
        "Passwörter und Passkeys vorhanden",
        "WhatsApp und WhatsApp Business übertragen",
        "Signal, Threema, Telegram",
        "E-Mail-Konten eingerichtet",
        "Smartwatch, Auto, Kopfhörer neu verbunden",
        "Sicherer Ordner separat gesichert",
        "Browser-Lesezeichen synchronisiert",
        "Wecker und Benachrichtigungen eingestellt",
        "Auf dem neuen Handy alles geprüft",
        "Erst danach: Konten abmelden und altes Handy löschen"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = Ui.screen(this).second
        val prefs = getSharedPreferences("checkliste", MODE_PRIVATE)
        fun add(v: android.view.View, top: Int) =
            box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = Ui.dp(this@ChecklistActivity, top) })
        add(Ui.header(this, "Checkliste", "Zum Abhaken", Ui.KOPF), 0)
        add(Ui.text(this, "Wichtig: Das Abhaken ersetzt kein Sichern. Es ist nur deine Gedächtnisstütze und bleibt auf diesem Handy. " +
            "Die App prüft nicht, ob ein Punkt wirklich erledigt ist, und es wird nichts gespeichert oder übertragen. " +
            "Was mit auf das neue Handy soll, musst du selbst erledigen oder auf der Startseite per ZIP exportieren.", 14f, Ui.GOLD, false), 10)
        for (p in punkte) add(CheckBox(this).apply {
            text = p
            textSize = 15f
            setTextColor(Ui.INK)
            isChecked = prefs.getBoolean(p, false)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(p, v).apply() }
        }, 8)
        add(Ui.button(this, "Zurück", true) { finish() }, 14)
    }
}
