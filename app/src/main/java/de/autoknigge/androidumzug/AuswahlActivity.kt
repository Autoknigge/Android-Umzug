package de.autoknigge.androidumzug

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Angekreuzt = kommt in die ZIP. Auf dem Handy wird nichts gelöscht. */
class AuswahlActivity : AdActivity() {
    private var gross = false
    private var index = 0
    private var ordner = ""
    private lateinit var box: LinearLayout
    private lateinit var scroll: ScrollView

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun add(v: View, top: Int = 8) =
        box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        gross = intent.getBooleanExtra("gross", false)
        box = Ui.screen(this).also { scroll = it.first }.second
        show()
    }

    private fun datum(t: Long) = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(Date(t))

    private fun check(e: Eintrag, label: String, change: (CheckBox, Boolean) -> Unit) = add(CheckBox(this).apply {
        text = label
        setTextColor(Ui.INK)
        isChecked = e.name !in Auswahl.ausgeschlossen
        setOnCheckedChangeListener { b, v -> change(b as CheckBox, v) }
    }, 6)

    private fun set(e: Eintrag, an: Boolean) {
        if (an) Auswahl.ausgeschlossen.remove(e.name) else Auswahl.ausgeschlossen.add(e.name)
    }

    private fun show() {
        box.removeAllViews()
        scroll.scrollTo(0, 0)
        if (gross) {
            add(Ui.header(this, "Große Dateien", "Haken entfernen = nicht mitnehmen", Ui.KOPF), 0)
            for (e in Auswahl.gross) check(e, "${Dateien.gb(e.size)}  ·  ${datum(e.zeit)}\n${e.name}") { _, v -> set(e, v) }
            add(Ui.button(this, "Schließen (Auswahl gilt für den Export)", true) { finish() }, 14)
            return
        }
        val groups = Auswahl.duplikate
        if (groups.isEmpty()) return finish()
        val g = groups[index]
        add(Ui.header(this, "Duplikate", "Gruppe ${index + 1} von ${groups.size}", Ui.KOPF), 0)

        val alleOrdner = groups.flatten().map { it.ordner }.distinct().sorted()
        add(Ui.button(this, "Ordner bevorzugen: " + ordner.ifEmpty { "wählen" }, false) {
            AlertDialog.Builder(this).setTitle("Ordner")
                .setItems(alleOrdner.toTypedArray()) { _, i -> ordner = alleOrdner[i]; show() }.show()
        })
        add(Ui.button(this, "Alle Duplikate daraus anwählen", false) {
            if (ordner.isEmpty()) return@button
            var n = 0
            for (gruppe in groups) {
                if (gruppe.none { it.ordner == ordner }) continue
                gruppe.forEach { set(it, it.ordner == ordner) }
                n++
            }
            AlertDialog.Builder(this).setMessage("In $n Gruppen angewendet.").setPositiveButton("OK", null).show()
            show()
        })

        add(Ui.text(this, "${g[0].name.substringAfterLast('/')} · ${Dateien.gb(g[0].size)}", 15f, Ui.GOLD, true), 12)
        if (g[0].name.substringAfterLast('.').lowercase() in Dateien.bilder) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                g[0].open().use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / sample > 700 || bounds.outHeight / sample > 700) sample *= 2
                val bitmap = g[0].open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                if (bitmap != null) add(ImageView(this).apply {
                    setImageBitmap(bitmap)
                    adjustViewBounds = true
                    maxHeight = dp(220)
                })
            } catch (e: Exception) {
                // keine Vorschau
            }
        }
        for (e in g) check(e, "${e.ordner}\n${e.name.substringAfterLast('/')} · ${datum(e.zeit)}") { b, v ->
            if (!v && g.count { it.name !in Auswahl.ausgeschlossen } == 1) {
                AlertDialog.Builder(this).setMessage("Diese Datei dann gar nicht mitnehmen?")
                    .setPositiveButton("Nicht mitnehmen") { _, _ -> set(e, false) }
                    .setNegativeButton("Behalten") { _, _ -> b.isChecked = true }
                    .setCancelable(false).show()
            } else set(e, v)
        }

        if (index < groups.size - 1) add(Ui.button(this, "Nächste Gruppe", true) { index++; show() }, 14)
        if (index > 0) add(Ui.button(this, "Vorige Gruppe", false) { index--; show() })
        add(Ui.button(this, "Auswahl zurücksetzen (je 1 behalten)", false) {
            for (gruppe in groups) {
                val keep = Dateien.bevorzugt(gruppe)
                gruppe.forEach { set(it, it === keep) }
            }
            show()
        })
        add(Ui.button(this, "Schließen (Auswahl gilt für den Export)", true) { finish() })
    }
}
