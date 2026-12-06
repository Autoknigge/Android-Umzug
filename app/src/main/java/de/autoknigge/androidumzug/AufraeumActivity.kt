package de.autoknigge.androidumzug

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

class AufraeumActivity : Activity() {
    private lateinit var box: LinearLayout
    private lateinit var scroll: ScrollView
    private var status: TextView? = null
    private val rang = ArrayList<String>()
    private val ausnahmen = HashSet<File>()
    private var intern = false
    private var ansicht = "ordner" // ordner, laeuft, uebersicht, bilder
    private var seite = 0
    private val handler = Handler(Looper.getMainLooper())
    private val loader = Executors.newSingleThreadExecutor()

    private val poll = object : Runnable {
        override fun run() {
            if (AufraeumService.running) {
                status?.text = AufraeumService.status
                handler.postDelayed(this, 500)
            } else {
                val text = AufraeumService.meldung
                AufraeumService.meldung = null
                if (!text.isNullOrEmpty()) AlertDialog.Builder(this@AufraeumActivity)
                    .setMessage(text).setPositiveButton("OK", null).show()
                ansicht = if (AufraeumService.gruppen != null) "uebersicht" else "ordner"
                                show()
            }
        }
    }

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun add(v: View, top: Int = 8) =
        box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })
    private fun text(s: String, top: Int = 8) = add(Ui.text(this, s, 14f, Ui.INK, false), top)
    private fun button(s: String, primary: Boolean = false, top: Int = 8, action: () -> Unit) =
        add(Ui.button(this, s, primary, action), top)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.screen(this).let { scroll = it.first; box = it.second }
        rang.addAll(getSharedPreferences("aufraeumen", MODE_PRIVATE).getString("rang", "")!!.split('\n').filter { it.isNotEmpty() })
    }

    override fun onResume() {
        super.onResume()
        if (AufraeumService.running) {
            ansicht = "laeuft"
            show()
            handler.post(poll)
        } else if (AufraeumService.meldung != null || ansicht == "laeuft") handler.post(poll)
        else show()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poll)
    }

    override fun onDestroy() {
        super.onDestroy()
        loader.shutdownNow()
    }

    private fun starte(work: (android.content.Context, (String) -> Unit) -> String) {
        AufraeumService.start(this, work)
        ansicht = "laeuft"
        show()
        handler.postDelayed(poll, 300)
    }

    private fun show() {
        box.removeAllViews()
        scroll.scrollTo(0, 0)
        status = null
        add(Ui.header(this, "Duplikate aufräumen", "Gleiche Fotos und Videos aussortieren", Ui.KOPF), 0)
        when (ansicht) {
            "laeuft" -> {
                status = Ui.text(this, AufraeumService.status, 15f, Ui.GOLD, true).also { add(it, 14) }
                text("Die Arbeit läuft im Hintergrund. Du kannst die App verlassen und in der Zwischenzeit etwas anderes tun. Eine Zeitangabe erscheint nach einigen Sekunden und ist nur eine Schätzung. Wenn alles fertig ist, öffnest du die App wieder (Benachrichtigung antippen).")
                button("Abbrechen (Suche später fortsetzen)") { AufraeumService.abbruch = true }
            }
            "uebersicht" -> uebersicht()
            "bilder" -> bilder()
            else -> auswahl()
        }
    }

    private fun auswahl() {
        val liste = AufraeumService.ordnerInfo
        if (liste == null) {
            text("Zuerst werden die Ordner gesucht, die Doppelte enthalten. Das kann beim ersten Mal dauern, danach geht es schneller.", 14)
            button("Ordner mit Duplikaten suchen", true, 12) {
                starte { c, progress ->
                    val found = Aufraeumen.ordner(c, { AufraeumService.abbruch }, progress)
                    AufraeumService.ordnerInfo = found
                    if (found == null) "Abgebrochen. Bereits Geprüftes ist gemerkt."
                    else if (found.isEmpty()) "Keine Duplikate gefunden." else ""
                }
            }
            return
        }
        if (liste.isEmpty()) {
            text("Keine Duplikate gefunden.", 14)
            button("Erneut suchen") { AufraeumService.ordnerInfo = null; show() }
            return
        }
        rang.retainAll(liste.keys)
        text("Nur Ordner mit Doppelten. Antippen = in die Rangfolge (1 = Kopie bleibt hier). " +
            "Die Kopie im Ordner mit Platz 1 bleibt. WhatsApp ist ausgenommen, SD-Karten ebenfalls.", 12)
        button("Vergleichen", true, 12) {
            if (rang.isEmpty()) return@button
            getSharedPreferences("aufraeumen", MODE_PRIVATE).edit().putString("rang", rang.joinToString("\n")).apply()
            val gewaehlt = ArrayList(rang)
            ausnahmen.clear()
            intern = gewaehlt.size == 1
            AufraeumService.gruppen = null
            starte { c, progress ->
                val found = Aufraeumen.suchen(c, gewaehlt, { AufraeumService.abbruch }, progress)
                AufraeumService.gruppen = found?.takeIf { it.isNotEmpty() }
                if (found == null) "Abgebrochen. Bereits Geprüftes ist gemerkt."
                else if (found.isEmpty()) "Keine identischen Dateien in diesen Ordnern." else ""
            }
        }
        if (rang.isNotEmpty()) button("Rangfolge leeren") { rang.clear(); show() }
        button("Ordnerliste neu suchen") { AufraeumService.ordnerInfo = null; show() }
        button("Letztes Verschieben rückgängig machen") {
            starte { c, progress -> Aufraeumen.rueckgaengig(c, progress) }
        }
        for ((name, info) in liste.entries.sortedBy { rang.indexOf(it.key).let { i -> if (i < 0) 9999 else i } }) {
            val platz = rang.indexOf(name)
            val label = (if (platz >= 0) "${platz + 1}.  " else "") + (if (name == ".") "(Hauptverzeichnis)" else name) + "  (${info.anzahl} Doppelte)" +
                info.mit.entries.sortedByDescending { it.value }.take(3).joinToString("") { "\n↔ ${it.key} (${it.value})" }
            button(label, platz >= 0) {
                val y = scroll.scrollY
                if (!rang.remove(name)) rang.add(name)
                show()
                scroll.post { scroll.scrollTo(0, y) }
            }
        }
    }

    private fun betroffen(): List<File> =
        AufraeumService.gruppen.orEmpty().flatMap { it.weg + if (intern) it.intern else emptyList() }

    private fun uebersicht() {
        val dateien = betroffen().filter { it !in ausnahmen }
        val bytes = dateien.sumOf { it.length() }
        add(Ui.text(this, "${dateien.size} Dateien, ${Dateien.gb(bytes)} aussortieren", 17f, Ui.GOLD, true), 14)
        for ((dir, files) in dateien.groupBy { it.parentFile }) {
            text("• ${files.size} aus ${dir?.relativeTo(Dateien.basis())?.path?.ifEmpty { "(Hauptverzeichnis)" }}", 4)
        }
        val anzahlIntern = AufraeumService.gruppen.orEmpty().sumOf { it.intern.size }
        if (anzahlIntern > 0) add(CheckBox(this).apply {
            this.text = "Auch $anzahlIntern Doppelte innerhalb des behaltenen Ordners"
            setTextColor(Ui.INK)
            isChecked = intern
            setOnCheckedChangeListener { _, v -> intern = v; show() }
        }, 12)
        button("Bilder ansehen / Auswahl ändern", false, 14) { seite = 0; ansicht = "bilder"; show() }
        button("Nach „${Aufraeumen.ZIEL}“ verschieben", true) {
            if (dateien.isEmpty()) return@button
            AlertDialog.Builder(this).setMessage("${dateien.size} Dateien verschieben? Je Gruppe bleibt eine Kopie am Platz.")
                .setPositiveButton("Verschieben") { _, _ ->
                    val groups = AufraeumService.gruppen.orEmpty()
                    val mit = intern
                    val ohne = HashSet(ausnahmen)
                    AufraeumService.gruppen = null
                    starte { c, progress -> Aufraeumen.verschieben(c, groups, mit, ohne, progress) }
                }
                .setNegativeButton("Abbrechen", null).show()
        }
        button("Andere Ordner wählen") { AufraeumService.gruppen = null; ansicht = "ordner"; show() }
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

    private fun bilder() {
        val alle = betroffen()
        val proSeite = 30
        val seiten = maxOf(1, (alle.size + proSeite - 1) / proSeite)
        seite = seite.coerceIn(0, seiten - 1)
        text("Rot mit ✕ = wird aussortiert. Antippen schaltet um, langer Druck zeigt die Kopie, die bleibt. Seite ${seite + 1} von $seiten", 12)
        button("Fertig", true) { ansicht = "uebersicht"; show() }
        val bleibt = HashMap<File, File>()
        for (g in AufraeumService.gruppen.orEmpty()) (g.weg + g.intern).forEach { bleibt[it] = g.behalten }
        for (reihe in alle.drop(seite * proSeite).take(proSeite).chunked(3)) {
            val row = LinearLayout(this)
            for (f in reihe) {
                val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                val name = Ui.text(this, f.name, 11f, Ui.INK, false).apply { maxLines = 2 }
                cell.addView(image, LinearLayout.LayoutParams(Ui.MATCH, dp(100)))
                cell.addView(name)
                val kept = bleibt[f]
                if (kept != null) {
                    cell.addView(Ui.text(this, "Bleibt: " + kept.relativeTo(Dateien.basis()).path, 10f, Ui.GOLD, false).apply { maxLines = 3 })
                    cell.setOnLongClickListener {
                        val v = ImageView(this).apply { adjustViewBounds = true }
                        loader.execute { val b = vorschau(kept); runOnUiThread { v.setImageBitmap(b) } }
                        AlertDialog.Builder(this).setTitle("Bleibt hier").setMessage(kept.relativeTo(Dateien.basis()).path)
                            .setView(v).setPositiveButton("OK", null).show()
                        true
                    }
                }
                fun mark() {
                    val an = f !in ausnahmen
                    cell.setBackgroundColor(if (an) android.graphics.Color.parseColor("#C62828") else android.graphics.Color.TRANSPARENT)
                    cell.setPadding(dp(3), dp(3), dp(3), dp(3))
                    name.text = (if (an) "✕ " else "") + f.name
                }
                mark()
                cell.setOnClickListener { if (!ausnahmen.remove(f)) ausnahmen.add(f); mark() }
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
        button("Alle markieren") { ausnahmen.clear(); show() }
        button("Keine markieren") { ausnahmen.addAll(alle); show() }
        button("Fertig") { ansicht = "uebersicht"; show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (ansicht == "bilder") { ansicht = "uebersicht"; show() }
        else @Suppress("DEPRECATION") super.onBackPressed()
    }
}
