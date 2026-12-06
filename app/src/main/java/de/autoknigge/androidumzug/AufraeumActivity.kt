package de.autoknigge.androidumzug

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
    private val rang = ArrayList<String>()   // Stufe 2: Reihenfolge, Platz 1 bleibt
    private val sel1 = LinkedHashSet<String>() // Stufe 1: gewählte Ordner
    private val ausnahmen = HashSet<File>()
    private var intern = false
    private var stufe = 0 // 0 Start, 1 im selben Ordner, 2 zwischen Ordnern
    private var bevorzugt = ""
    private var ansicht = "start" // start, ordner, laeuft, uebersicht, bilder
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
                ansicht = if (AufraeumService.gruppen != null) "uebersicht" else if (stufe == 0) "start" else "ordner"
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
            "ordner" -> ordnerListe()
            else -> start()
        }
    }

    private fun start() {
        text("Erst Doppelte im selben Ordner aufräumen, danach Doppelte zwischen Ordnern. Gleiche Regeln für Fotos und Videos (nur exakt gleicher Inhalt). WhatsApp und SD-Karten sind ausgenommen. Es wird nichts gelöscht, nur nach „${Aufraeumen.ZIEL}“ verschoben.", 12)
        button("1 · Doppelte im selben Ordner", true, 14) { stufe = 1; ansicht = "ordner"; show() }
        button("2 · Doppelte zwischen Ordnern", true) { stufe = 2; ansicht = "ordner"; show() }
        button("🗂 Aussortiert verwalten") { startActivity(android.content.Intent(this, AussortiertActivity::class.java)) }
        button("Letztes Verschieben rückgängig machen") {
            starte { c, progress -> Aufraeumen.rueckgaengig(c, progress) }
        }
        button("Zurück") { finish() }
    }

    private fun vorsuche() = button("Ordner mit Duplikaten suchen", true, 12) {
        starte { c, progress ->
            val found = Aufraeumen.ordner(c, { AufraeumService.abbruch }, progress)
            AufraeumService.ordnerInfo = found
            if (found == null) "Abgebrochen. Bereits Geprüftes ist gemerkt."
            else if (found.isEmpty()) "Keine Duplikate gefunden." else ""
        }
    }

    private fun ordnerListe() {
        val liste = AufraeumService.ordnerInfo
        add(Ui.text(this, if (stufe == 1) "1 · Doppelte im selben Ordner" else "2 · Doppelte zwischen Ordnern", 16f, Ui.GOLD, true), 12)
        if (liste == null) {
            text("Zuerst werden die Ordner gesucht, die Doppelte enthalten. Das kann beim ersten Mal dauern, danach geht es schneller.", 8)
            vorsuche()
            button("Zurück") { stufe = 0; ansicht = "start"; show() }
            return
        }
        val gefiltert = liste.filter { if (stufe == 1) it.value.intern > 0 else it.value.mit.isNotEmpty() }
        if (gefiltert.isEmpty()) {
            text(if (stufe == 1) "Keine Doppelten innerhalb eines Ordners." else "Keine Doppelten zwischen Ordnern.", 8)
            button("Ordnerliste neu suchen") { AufraeumService.ordnerInfo = null; show() }
            button("Zurück") { stufe = 0; ansicht = "start"; show() }
            return
        }
        rang.retainAll(gefiltert.keys)
        sel1.retainAll(gefiltert.keys)
        fun name(n: String) = if (n == ".") "(Hauptverzeichnis)" else n
        if (stufe == 1) {
            text("Ordner antippen zum Auswählen. Pro Ordner bleibt je Datei eine Kopie (die älteste).", 8)
            button("Aufräumen", true, 12) {
                if (sel1.isEmpty()) return@button
                val gewaehlt = ArrayList(sel1)
                ausnahmen.clear()
                intern = true
                bevorzugt = ""
                AufraeumService.gruppen = null
                starte { c, progress ->
                    val found = Aufraeumen.suchen(c, gewaehlt, true, { AufraeumService.abbruch }, progress)
                    AufraeumService.gruppen = found?.takeIf { it.isNotEmpty() }
                    if (found == null) "Abgebrochen. Bereits Geprüftes ist gemerkt."
                    else if (found.isEmpty()) "Keine identischen Dateien gefunden." else ""
                }
            }
            button("Alle auswählen") { sel1.addAll(gefiltert.keys); show() }
            button("Keine auswählen") { sel1.clear(); show() }
            for ((n, info) in gefiltert) {
                button((if (n in sel1) "☑ " else "☐ ") + name(n) + "  (${info.intern} zum Aussortieren)", n in sel1) {
                    val y = scroll.scrollY
                    if (!sel1.remove(n)) sel1.add(n)
                    show()
                    scroll.post { scroll.scrollTo(0, y) }
                }
            }
        } else {
            text("Ordner antippen. Der zuerst angetippte (Platz 1) ist der bevorzugte Ordner: dort bleiben die Bilder, die anderen Kopien werden aussortiert. Danach folgt Platz 2 usw.", 8)
            button("Vergleichen", true, 12) {
                val gewaehlt = ArrayList(rang)
                val paare = gewaehlt.any { a -> gefiltert[a]?.mit?.keys?.any { it in gewaehlt } == true }
                if (gewaehlt.size < 2 || !paare) {
                    AlertDialog.Builder(this).setMessage("Bitte mindestens 2 Ordner wählen, die miteinander Doppelte haben (siehe ↔ in der Liste).")
                        .setPositiveButton("OK", null).show()
                    return@button
                }
                getSharedPreferences("aufraeumen", MODE_PRIVATE).edit().putString("rang", gewaehlt.joinToString("\n")).apply()
                ausnahmen.clear()
                intern = false
                bevorzugt = gewaehlt[0]
                AufraeumService.gruppen = null
                starte { c, progress ->
                    val found = Aufraeumen.suchen(c, gewaehlt, false, { AufraeumService.abbruch }, progress)
                    AufraeumService.gruppen = found?.takeIf { it.isNotEmpty() }
                    if (found == null) "Abgebrochen. Bereits Geprüftes ist gemerkt."
                    else if (found.isEmpty()) "Keine identischen Dateien in diesen Ordnern." else ""
                }
            }
            if (rang.isNotEmpty()) button("Auswahl leeren") { rang.clear(); show() }
            for ((n, info) in gefiltert.entries.sortedBy { rang.indexOf(it.key).let { i -> if (i < 0) 9999 else i } }) {
                val platz = rang.indexOf(n)
                val kopf = when {
                    platz == 0 -> "Hier behalten:  "
                    platz > 0 -> "Danach (${platz + 1}):  "
                    else -> ""
                }
                button(kopf + name(n) + "  (${info.mit.values.sum()} auch woanders)" +
                    info.mit.entries.sortedByDescending { it.value }.take(3).joinToString("") { "\n↔ ${name(it.key)} (${it.value})" }, platz >= 0) {
                    val y = scroll.scrollY
                    if (!rang.remove(n)) rang.add(n)
                    show()
                    scroll.post { scroll.scrollTo(0, y) }
                }
            }
        }
        button("Ordnerliste neu suchen", false, 14) { AufraeumService.ordnerInfo = null; show() }
        button("Zurück") { stufe = 0; ansicht = "start"; show() }
    }

    private fun betroffen(): List<File> =
        AufraeumService.gruppen.orEmpty().flatMap { it.weg + if (intern) it.intern else emptyList() }

    private fun uebersicht() {
        val dateien = betroffen().filter { it !in ausnahmen }
        val bytes = dateien.sumOf { it.length() }
        add(Ui.text(this, "${dateien.size} Dateien, ${Dateien.gb(bytes)} aussortieren", 17f, Ui.GOLD, true), 14)
        if (bevorzugt.isNotEmpty()) text("Bevorzugt (bleibt): ${if (bevorzugt == ".") "(Hauptverzeichnis)" else bevorzugt}", 4)
        for ((dir, files) in dateien.groupBy { it.parentFile }) {
            text("• ${files.size} aus ${dir?.relativeTo(Dateien.basis())?.path?.ifEmpty { "(Hauptverzeichnis)" }}", 4)
        }
        val anzahlIntern = AufraeumService.gruppen.orEmpty().sumOf { it.intern.size }
        if (stufe == 2 && anzahlIntern > 0) add(CheckBox(this).apply {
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
                    AufraeumService.ordnerInfo = null
                    stufe = 0
                    starte { c, progress -> Aufraeumen.verschieben(c, groups, mit, ohne, progress) }
                }
                .setNegativeButton("Abbrechen", null).show()
        }
        button("Abbrechen, andere Ordner wählen") { AufraeumService.gruppen = null; ansicht = "ordner"; show() }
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
        button("Zurück zur Übersicht", true) { ansicht = "uebersicht"; show() }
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
                    cell.setBackgroundColor(if (an) Color.parseColor("#C62828") else Color.TRANSPARENT)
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
        button("Zurück zur Übersicht") { ansicht = "uebersicht"; show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (ansicht) {
            "bilder" -> { ansicht = "uebersicht"; show() }
            "ordner" -> { stufe = 0; ansicht = "start"; show() }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }
}
