package de.autoknigge.androidumzug

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import java.io.File

/** Ordner „Aussortiert“ ansehen, zurücklegen oder endgültig löschen. */
class AussortiertActivity : AdActivity() {
    private var dateien: List<File> = emptyList()
    private val auswahl = HashSet<File>()
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        meldung("Wird geladen …")
    }

    override fun onResume() {
        super.onResume()
        if (busy) return
        busy = true
        Thread {
            val liste = Aufraeumen.inhalt()
            runOnUiThread {
                busy = false
                dateien = liste
                auswahl.retainAll(liste.toSet())
                show()
            }
        }.start()
    }

    private fun meldung(text: String) {
        val root = Raster.root(this)
        root.addView(Ui.header(this, "Aussortiert", "Ordner „${Aufraeumen.ZIEL}“ verwalten", Ui.KOPF))
        root.addView(Ui.text(this, text, 16f, Ui.GOLD, true), LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = Ui.dp(this@AussortiertActivity, 14) })
    }

    private fun arbeiten(text: String, job: () -> String) {
        busy = true
        meldung(text)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread {
            val result = try { job() } catch (e: Throwable) { "Fehler: ${e.message}" }
            runOnUiThread {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                busy = false
                auswahl.clear()
                AlertDialog.Builder(this).setMessage(result).setPositiveButton("OK", null).show()
                onResume()
            }
        }.start()
    }

    private fun show() {
        val root = Raster.root(this)
        root.addView(Ui.text(this, "Aussortiert", 18f, Ui.GOLD, true))
        if (dateien.isEmpty()) {
            root.addView(Ui.text(this, "Der Ordner „${Aufraeumen.ZIEL}“ ist leer.", 15f, Ui.INK, false))
            root.addView(Raster.knopf(this, "Zurück", true) { finish() })
            return
        }
        val info = Ui.text(this, "", 14f, Ui.INK, false)
        root.addView(info)
        root.addView(Ui.text(this, "Zurücklegen = zurück an den alten Ort. Löschen ist endgültig, erst dann wird Platz frei. Antippen = auswählen (rot).", 11f, Ui.INK, false))
        val zurueck: Button
        val loeschen: Button
        fun gewaehlt() = dateien.filter { it in auswahl }
        zurueck = Raster.knopf(this, "", true) {
            val g = gewaehlt()
            if (g.isNotEmpty()) arbeiten("Lege zurück …") { Aufraeumen.zuruecklegen(applicationContext, g) }
        }
        loeschen = Raster.knopf(this, "", false) {
            val g = gewaehlt()
            if (g.isNotEmpty()) bestaetigen(g)
        }
        lateinit var raster: Raster
        fun aktual() {
            val g = gewaehlt()
            info.text = "${dateien.size} Dateien, ${Dateien.gb(dateien.sumOf { it.length() })}  ·  ${g.size} ausgewählt"
            zurueck.text = "Zurücklegen (${g.size})"
            loeschen.text = "Löschen (${g.size})"
        }
        aktual()
        root.addView(Raster.zeile(this, zurueck, loeschen))
        root.addView(Raster.zeile(this,
            Raster.knopf(this, "Alle auswählen", false) { auswahl.addAll(dateien); aktual(); raster.refresh() },
            Raster.knopf(this, "Keine auswählen", false) { auswahl.clear(); aktual(); raster.refresh() }))
        root.addView(Raster.zeile(this,
            Raster.knopf(this, "Alle zurücklegen", false) { arbeiten("Lege zurück …") { Aufraeumen.zuruecklegen(applicationContext, dateien) } },
            Raster.knopf(this, "Alle löschen", false) { bestaetigen(dateien) }))
        raster = Raster(this, dateien, { it in auswahl }, Color.parseColor("#C62828"),
            { it.name }, { Dateien.gb(it.length()) },
            { f -> if (!auswahl.remove(f)) auswahl.add(f); aktual() }, null)
        root.addView(raster.view, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f).apply { topMargin = Ui.dp(this@AussortiertActivity, 6) })
    }

    private fun bestaetigen(files: List<File>) {
        AlertDialog.Builder(this).setTitle("Endgültig löschen?")
            .setMessage("${files.size} Dateien (${Dateien.gb(files.sumOf { it.length() })}) werden unwiderruflich gelöscht.")
            .setPositiveButton("Löschen") { _, _ -> arbeiten("Lösche …") { Aufraeumen.loeschen(applicationContext, files) } }
            .setNegativeButton("Abbrechen", null).show()
    }
}
