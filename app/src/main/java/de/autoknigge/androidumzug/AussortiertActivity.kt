package de.autoknigge.androidumzug

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File
import java.util.concurrent.Executors

/** Ordner „Aussortiert“ ansehen, zurücklegen oder endgültig löschen. */
class AussortiertActivity : Activity() {
    private lateinit var box: LinearLayout
    private lateinit var scroll: ScrollView
    private var dateien: List<File> = emptyList()
    private val auswahl = HashSet<File>()
    private var seite = 0
    private var busy = false
    private val loader = Executors.newSingleThreadExecutor()

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun add(v: View, top: Int = 8) =
        box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })
    private fun button(s: String, primary: Boolean = false, top: Int = 8, action: () -> Unit) =
        add(Ui.button(this, s, primary) { if (!busy) action() }, top)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.screen(this).let { scroll = it.first; box = it.second }
    }

    override fun onResume() {
        super.onResume()
        laden()
    }

    override fun onDestroy() {
        super.onDestroy()
        loader.shutdownNow()
    }

    private fun laden() {
        busy = true
        add(Ui.text(this, "Wird geladen …", 14f, Ui.INK, false), 14)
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

    private fun arbeiten(text: String, job: () -> String) {
        busy = true
        box.removeAllViews()
        add(Ui.text(this, text, 16f, Ui.GOLD, true), 14)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread {
            val result = try { job() } catch (e: Throwable) { "Fehler: ${e.message}" }
            runOnUiThread {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                busy = false
                auswahl.clear()
                AlertDialog.Builder(this).setMessage(result).setPositiveButton("OK", null).show()
                laden()
            }
        }.start()
    }

    private fun vorschau(f: File): Bitmap? = try {
        if (f.extension.lowercase() in Dateien.bilder) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 300 || bounds.outHeight / sample > 300) sample *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } else {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(f.path)
                r.frameAtTime?.let { Bitmap.createScaledBitmap(it, 300, 300 * it.height / it.width, true) }
            } finally {
                r.release()
            }
        }
    } catch (e: Throwable) {
        null
    }

    private fun show() {
        box.removeAllViews()
        scroll.scrollTo(0, 0)
        add(Ui.header(this, "Aussortiert", "Ordner „${Aufraeumen.ZIEL}“ verwalten", Ui.KOPF), 0)
        if (dateien.isEmpty()) {
            add(Ui.text(this, "Der Ordner ist leer.", 15f, Ui.INK, false), 14)
            button("Zurück", true, 14) { finish() }
            return
        }
        add(Ui.text(this, "${dateien.size} Dateien, ${Dateien.gb(dateien.sumOf { it.length() })}", 17f, Ui.GOLD, true), 14)
        add(Ui.text(this, "Zurücklegen = zurück an den alten Ort. Löschen ist endgültig; erst dann wird Platz frei.", 13f, Ui.INK, false), 6)
        val gewaehlt = dateien.filter { it in auswahl }
        button("Ausgewählte zurücklegen (${gewaehlt.size})", true, 12) {
            if (gewaehlt.isNotEmpty()) arbeiten("Lege zurück …") { Aufraeumen.zuruecklegen(applicationContext, gewaehlt) }
        }
        button("Ausgewählte endgültig löschen (${gewaehlt.size})") {
            if (gewaehlt.isNotEmpty()) bestaetigen(gewaehlt)
        }
        button("Alle zurücklegen") { arbeiten("Lege zurück …") { Aufraeumen.zuruecklegen(applicationContext, dateien) } }
        button("Alle endgültig löschen (Ordner leeren)") { bestaetigen(dateien) }
        button("Alle auswählen") { auswahl.addAll(dateien); show() }
        button("Keine auswählen") { auswahl.clear(); show() }

        val proSeite = 30
        val seiten = (dateien.size + proSeite - 1) / proSeite
        seite = seite.coerceIn(0, seiten - 1)
        add(Ui.text(this, "Antippen = auswählen (gelb). Seite ${seite + 1} von $seiten", 13f, Ui.INK, false), 14)
        for (reihe in dateien.drop(seite * proSeite).take(proSeite).chunked(3)) {
            val row = LinearLayout(this)
            for (f in reihe) {
                val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                cell.addView(image, LinearLayout.LayoutParams(Ui.MATCH, dp(100)))
                cell.addView(Ui.text(this, f.name, 11f, Ui.INK, false).apply { maxLines = 2 })
                cell.addView(Ui.text(this, Dateien.gb(f.length()), 10f, Ui.GOLD, false))
                fun mark() {
                    cell.setBackgroundColor(if (f in auswahl) Color.parseColor("#B8921F") else Color.TRANSPARENT)
                    cell.setPadding(dp(3), dp(3), dp(3), dp(3))
                }
                mark()
                cell.setOnClickListener { if (!auswahl.remove(f)) auswahl.add(f); mark() }
                row.addView(cell, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { marginEnd = dp(4) })
                loader.execute {
                    val bitmap = vorschau(f)
                    runOnUiThread { image.setImageBitmap(bitmap) }
                }
            }
            repeat(3 - reihe.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            add(row)
        }
        if (seite < seiten - 1) button("Nächste Seite", true, 14) { seite++; show() }
        if (seite > 0) button("Vorige Seite") { seite--; show() }
        button("Zurück") { finish() }
    }

    private fun bestaetigen(files: List<File>) {
        AlertDialog.Builder(this).setTitle("Endgültig löschen?")
            .setMessage("${files.size} Dateien (${Dateien.gb(files.sumOf { it.length() })}) werden unwiderruflich gelöscht.")
            .setPositiveButton("Löschen") { _, _ -> arbeiten("Lösche …") { Aufraeumen.loeschen(applicationContext, files) } }
            .setNegativeButton("Abbrechen", null).show()
    }
}
