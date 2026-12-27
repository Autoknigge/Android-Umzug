package de.autoknigge.androidumzug

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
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

class AufraeumActivity : AdActivity() {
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
    private var imGrid = false
    private var rangModus = false
    private var letzterRang: List<String> = emptyList()

    private val poll = object : Runnable {
        override fun run() {
            if (AufraeumService.running) {
                status?.text = AufraeumService.status
                handler.postDelayed(this, 500)
            } else {
                if (AufraeumService.dateiNeu) {
                    AufraeumService.dateiNeu = false
                    startActivity(android.content.Intent(this@AufraeumActivity, DoppelteDateienActivity::class.java))
                }
                val text = AufraeumService.meldung
                AufraeumService.meldung = null
                if (!text.isNullOrEmpty()) AlertDialog.Builder(this@AufraeumActivity)
                    .setMessage(text).setPositiveButton("OK", null).show()
                ansicht = if (AufraeumService.gruppen != null) "uebersicht" else if (AufraeumService.detail != null) "ordnerAnsicht" else if (stufe == 0) "start" else "ordner"
                show()
            }
        }
    }

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun add(v: View, top: Int = 8) =
        box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })
    private fun text(s: String, top: Int = 8) = add(Ui.text(this, s, 14f, Ui.INK, false), top)
    /** rot: gewählte Einträge deutlich rot. */
    private fun button(s: String, primary: Boolean = false, top: Int = 8, rot: Boolean = false, action: () -> Unit) {
        val b = Ui.button(this, s, primary, action)
        if (rot) {
            b.setBackgroundColor(Color.parseColor("#C62828"))
            b.setTextColor(Color.WHITE)
        }
        add(b, top)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.screen(this).let { scroll = it.first; box = it.second }
        Aufraeumen.laden(this)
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

    private fun starte(work: (android.content.Context, (String) -> Unit) -> String) {
        AufraeumService.start(this, work)
        ansicht = "laeuft"
        show()
        handler.postDelayed(poll, 300)
    }

    private fun show() {
        if (ansicht == "bilder") return bilder()
        if (ansicht == "ordnerAnsicht") return ordnerAnsicht()
        if (imGrid) {
            setContentView(scroll)
            imGrid = false
        }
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
            "ordner" -> ordnerListe()
            else -> start()
        }
    }

    private fun start() {
        text("Erst Doppelte im selben Ordner aufräumen, danach Doppelte zwischen Ordnern. Gleiche Regeln für Fotos und Videos (nur exakt gleicher Inhalt). WhatsApp und SD-Karten sind ausgenommen. Es wird nichts gelöscht, nur nach „${Aufraeumen.ZIEL}“ verschoben.", 12)
        button("📄 Doppelte Dateien · große zuerst", true, 14) {
            AufraeumService.dateiGruppen = null
            starte { c, progress ->
                val g = Aufraeumen.alleDoppelten(c, { AufraeumService.abbruch }, progress)
                AufraeumService.dateiGruppen = g
                AufraeumService.dateiNeu = !g.isNullOrEmpty()
                if (g == null) "Abgebrochen. Bereits Geprüftes ist gemerkt."
                else if (g.isEmpty()) "Keine doppelten Dateien (ab 100 KB) gefunden." else ""
            }
        }
        button("📁 Doppelte im selben Ordner", true) { stufe = 1; ansicht = "ordner"; show() }
        button("🔀 Doppelte zwischen Ordnern", true) { stufe = 2; ansicht = "ordner"; show() }
        button("🛡 Ordner schützen (nie anfassen)", top = 8, rot = false) { schuetzen() }
        (box.getChildAt(box.childCount - 1) as? android.widget.Button)?.let { b ->
            val c = Ui.farbe("#F4660B")
            b.background = Ui.tile3d(this, c.fill)
            b.setTextColor(c.title)
        }
        button("🗂 Aussortiert verwalten") { startActivity(android.content.Intent(this, AussortiertActivity::class.java)) }
        button("Letztes Verschieben rückgängig machen") {
            starte { c, progress -> Aufraeumen.rueckgaengig(c, progress) }
        }
        button("Zurück") { finish() }
    }

    private fun schuetzen() {
        Thread {
            val liste = Aufraeumen.medienListe()
            runOnUiThread {
                val b = Baeume.schutz
                b.bauen(liste)
                val alle = b.allePfade()
                fun norm(p: String) = p.ifEmpty { "." }
                b.aus.clear()
                b.aus.addAll(alle.filter { norm(it) !in Aufraeumen.geschuetzt })
                b.abschluss = {
                    Aufraeumen.setzeSchutz(this, alle.filter { b.an(it) }.map { norm(it) })
                    AufraeumService.ordnerInfo = null
                    AufraeumService.detail = null
                }
                Baeume.aktiv = b
                startActivity(android.content.Intent(this, OrdnerAuswahlActivity::class.java))
            }
        }.start()
    }

    /** Dialog: Ordnerpaare, bei denen gleiche Bilder Absicht sind. Haken = bewusst, wird nie vorgeschlagen. */
    private fun paareDialog(gefiltert: Map<String, Aufraeumen.Info>) {
        fun name(n: String) = if (n == ".") "(Hauptverzeichnis)" else n
        val neu = LinkedHashMap<String, String>() // schluessel -> Text
        for (k in Aufraeumen.paare) {
            val (a, b) = k.split('\t').let { it[0] to it.getOrElse(1) { "" } }
            neu[k] = "${name(a)} ↔ ${name(b)}"
        }
        for ((a, info) in gefiltert) for ((b, n) in info.mit) {
            val k = Aufraeumen.paarSchluessel(a, b)
            if (k !in neu) neu[k] = "${name(a)} ↔ ${name(b)}  ($n gleiche)"
        }
        if (neu.isEmpty()) {
            AlertDialog.Builder(this).setMessage("Keine Ordnerpaare mit gleichen Bildern vorhanden.").setPositiveButton("OK", null).show()
            return
        }
        val keys = neu.keys.toList()
        val checked = BooleanArray(keys.size) { keys[it] in Aufraeumen.paare }
        AlertDialog.Builder(this).setTitle("Gleiche Bilder sind Absicht")
            .setMultiChoiceItems(keys.map { neu[it] }.toTypedArray(), checked) { _, i, v -> checked[i] = v }
            .setPositiveButton("Merken") { _, _ ->
                Aufraeumen.setzePaare(this, keys.filterIndexed { i, _ -> checked[i] })
                AufraeumService.ordnerInfo = null
                AufraeumService.detail = null
                show()
            }
            .setNegativeButton("Abbrechen", null).show()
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
        add(Ui.text(this, if (stufe == 1) "📁 Doppelte im selben Ordner" else "🔀 Doppelte zwischen Ordnern", 16f, Ui.GOLD, true), 12)
        if (liste == null) {
            text("Zuerst werden die Ordner gesucht, die Doppelte enthalten. Das kann beim ersten Mal dauern, danach geht es schneller.", 8)
            vorsuche()
            button("Zurück") { stufe = 0; ansicht = "start"; show() }
            return
        }
        val gefiltert = liste.filter { if (stufe == 1) it.value.intern > 0 else it.value.mit.isNotEmpty() }
        if (gefiltert.isEmpty()) {
            text(if (stufe == 1) "Keine Doppelten innerhalb eines Ordners." else "Keine Doppelten zwischen Ordnern.", 8)
            if (stufe == 2) button("Bewusste Kopien festlegen …") { paareDialog(gefiltert) }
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
                button((if (n in sel1) "☑ " else "☐ ") + name(n) + "  (${info.intern} zum Aussortieren)", false, 8, n in sel1) {
                    val y = scroll.scrollY
                    if (!sel1.remove(n)) sel1.add(n)
                    show()
                    scroll.post { scroll.scrollTo(0, y) }
                }
            }
        } else if (!rangModus) {
            text("Ordner antippen: Du siehst alle Doppelten darin und entscheidest dort, ob sie hier bleiben oder aussortiert werden.", 8)
            for ((n, info) in gefiltert) {
                button(name(n) + "  (${info.woanders} Dateien auch in anderen Ordnern)" +
                    info.mit.entries.sortedByDescending { it.value }.take(3).joinToString("") { "\n↔ ${name(it.key)} (${it.value})" }, false) { openFolder(n) }
            }
            button("Mehrere Ordner in Rangfolge …", false, 14) { rangModus = true; show() }
            button("Bewusste Kopien festlegen …") { paareDialog(gefiltert) }
        } else {
            button("Zurück zur Einzel-Ansicht", false, 8) { rangModus = false; rang.clear(); show() }
            text("Ordner antippen: Er ist Platz 1 (Bilder bleiben dort), seine Partner (↔) werden automatisch als Platz 2 usw. mitgewählt. Nicht gewünschte Partner wieder antippen, Reihenfolge mit ▲ ▼ ändern.", 8)
            button("Vergleichen", true, 12) {
                val gewaehlt = ArrayList(rang)
                letzterRang = gewaehlt
                val paare = gewaehlt.any { a -> gefiltert[a]?.mit?.keys?.any { it in gewaehlt } == true }
                if (gewaehlt.size < 2 || !paare) {
                    val erster = gewaehlt.firstOrNull()
                    val partner = erster?.let { gefiltert[it]?.mit?.keys?.joinToString(", ") { p -> name(p) } }.orEmpty()
                    AlertDialog.Builder(this).setMessage(
                        if (erster == null) "Bitte einen Ordner antippen. Seine Partnerordner (↔) werden automatisch mitgewählt."
                        else "${name(erster)} hat Doppelte mit: $partner. Bitte mindestens einen davon auch wählen.")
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
            if (rang.size >= 2) button("Reihenfolge umdrehen") { rang.reverse(); show() }
            for ((n, info) in gefiltert.entries.sortedBy { rang.indexOf(it.key).let { i -> if (i < 0) 9999 else i } }) {
                val platz = rang.indexOf(n)
                val kopf = when {
                    platz == 0 -> "Hier behalten:  "
                    platz > 0 -> "Danach (${platz + 1}):  "
                    else -> ""
                }
                button(kopf + name(n) + "  (${info.woanders} auch woanders)" +
                    info.mit.entries.sortedByDescending { it.value }.take(3).joinToString("") { "\n↔ ${name(it.key)} (${it.value})" }, false, 8, platz >= 0) {
                    val y = scroll.scrollY
                    if (!rang.remove(n)) {
                        rang.add(n)
                        // Partnerordner mit Doppelten gleich mitwählen (die meisten zuerst)
                        info.mit.entries.sortedByDescending { it.value }.map { it.key }
                            .filter { it in gefiltert && it !in rang }.forEach { rang.add(it) }
                    }
                    show()
                    scroll.post { scroll.scrollTo(0, y) }
                }
                if (platz >= 0) add(Raster.zeile(this,
                    Raster.knopf(this, "▲ höher", false) { schiebe(platz, -1) },
                    Raster.knopf(this, "▼ tiefer", false) { schiebe(platz, 1) }), 2)
            }
        }
        button("Ordnerliste neu suchen", false, 14) { AufraeumService.ordnerInfo = null; show() }
        button("Zurück") { stufe = 0; ansicht = "start"; show() }
    }

    private fun openFolder(n: String) {
        AufraeumService.detail = null
        starte { c, progress ->
            val d = Aufraeumen.detail(c, n, { AufraeumService.abbruch }, progress)
            AufraeumService.detail = d
            if (d == null) "Abgebrochen. Bereits Geprüftes ist gemerkt." else ""
        }
    }

    private fun ordnerAnsicht() {
        val d = AufraeumService.detail
        if (d == null) {
            ansicht = "ordner"
            return show()
        }
        imGrid = true
        fun name(n: String) = if (n == ".") "(Hauptverzeichnis)" else n
        val root = Raster.root(this)
        root.addView(Ui.text(this, name(d.ordner), 16f, Ui.GOLD, true))
        root.addView(Ui.text(this, "${d.treffer.size} Dateien mit Kopien. Unten steht, wo die Kopien liegen. Antippen (rot ⛔) = diese Datei in ALLEN Ordnern aussortieren.", 12f, Ui.INK, false))
        fun waehlen(liste: List<Aufraeumen.Gruppe>, bevorzugtOrdner: String) {
            if (liste.isEmpty()) {
                AlertDialog.Builder(this).setMessage("Hier gibt es nichts zu tun.").setPositiveButton("OK", null).show()
                return
            }
            ausnahmen.clear()
            intern = false
            letzterRang = emptyList()
            bevorzugt = bevorzugtOrdner
            AufraeumService.detail = null
            AufraeumService.gruppen = liste
            ansicht = "uebersicht"
            show()
        }
        val a = Aufraeumen.behaltenHier(d)
        val b = Aufraeumen.aussortierenHier(d)
        root.addView(Raster.knopf(this, "Hier behalten · ${a.sumOf { it.weg.size }} Kopien woanders aussortieren", true) { waehlen(a, d.ordner) })
        root.addView(Raster.knopf(this, "Aus diesem Ordner aussortieren · ${b.sumOf { it.weg.size }} Dateien", false) { waehlen(b, "") })
        val entfernen = HashSet<File>()
        val alleKnopf = Raster.knopf(this, "", false) {
            if (entfernen.isEmpty()) {
                AlertDialog.Builder(this).setMessage("Bitte erst Bilder/Videos antippen (rot).").setPositiveButton("OK", null).show()
                return@knopf
            }
            waehlen(d.gruppen.filter { g -> g.any { it in entfernen } }.map { g -> Aufraeumen.Gruppe(g[0], g.drop(1), emptyList(), true) }, "")
        }
        fun aktual() { alleKnopf.text = "Markierte in ALLEN Ordnern aussortieren (${entfernen.size})" }
        aktual()
        root.addView(alleKnopf)
        root.addView(Raster.knopf(this, "Zurück zur Ordnerliste", false) { AufraeumService.detail = null; ansicht = "ordner"; show() })
        val map = d.treffer.associateBy { it.datei }
        val raster = Raster(this, d.treffer.map { it.datei }, { it in entfernen }, Color.parseColor("#C62828"),
            { (if (it in entfernen) "⛔ " else "") + it.name },
            { f ->
                val t = map[f]
                val teile = ArrayList<String>()
                if (t != null && t.woanders.isNotEmpty())
                    teile.add("auch in: " + t.woanders.map { it.parentFile!!.relativeTo(Dateien.basis()).path.ifEmpty { "(Hauptverzeichnis)" } }.distinct().joinToString(", "))
                if (t != null && t.selben.isNotEmpty()) teile.add("${t.selben.size} Kopie(n) im selben Ordner")
                teile.joinToString("\n")
            }, { f -> if (!entfernen.remove(f)) entfernen.add(f); aktual() }, null)
        root.addView(raster.view, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f).apply { topMargin = Ui.dp(this@AufraeumActivity, 6) })
    }

    private fun schiebe(i: Int, d: Int) {
        val j = i + d
        if (j in rang.indices) java.util.Collections.swap(rang, i, j)
        show()
    }

    private fun bevorzugtWechseln() {
        val liste = letzterRang
        AlertDialog.Builder(this).setTitle("Hier behalten")
            .setItems(liste.map { if (it == ".") "(Hauptverzeichnis)" else it }.toTypedArray()) { _, i ->
                val neu = listOf(liste[i]) + liste.filterIndexed { k, _ -> k != i }
                letzterRang = neu
                rang.clear()
                rang.addAll(neu)
                getSharedPreferences("aufraeumen", MODE_PRIVATE).edit().putString("rang", neu.joinToString("\n")).apply()
                bevorzugt = neu[0]
                ausnahmen.clear()
                AufraeumService.gruppen = Aufraeumen.neuSortieren(AufraeumService.gruppen.orEmpty(), neu)
                show()
            }.show()
    }

    private fun betroffen(): List<File> =
        AufraeumService.gruppen.orEmpty().flatMap { it.weg + (if (intern) it.intern else emptyList()) + (if (it.auchBehalten) listOf(it.behalten) else emptyList()) }

    private fun verschiebenFragen() {
        val dateien = betroffen().filter { it !in ausnahmen }
        if (dateien.isEmpty()) return
        AlertDialog.Builder(this).setMessage("${dateien.size} Dateien verschieben? Je Gruppe bleibt eine Kopie am Platz.")
            .setPositiveButton("Verschieben") { _, _ ->
                val groups = AufraeumService.gruppen.orEmpty()
                val mit = intern
                val ohne = HashSet(ausnahmen)
                AufraeumService.gruppen = null
                starte { c, progress ->
                    val text = Aufraeumen.verschieben(c, groups, mit, ohne, progress)
                    // Ordnerliste neu aufbauen (geprüfte Dateien sind gemerkt, das geht schnell)
                    progress("Ordnerliste wird aktualisiert …")
                    AufraeumService.ordnerInfo = Aufraeumen.ordner(c, { false }, progress)
                    text
                }
            }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun uebersicht() {
        val dateien = betroffen().filter { it !in ausnahmen }
        val bytes = dateien.sumOf { it.length() }
        add(Ui.text(this, "${dateien.size} Dateien, ${Dateien.gb(bytes)} aussortieren", 17f, Ui.GOLD, true), 14)
        val komplettN = AufraeumService.gruppen.orEmpty().count { it.auchBehalten }
        if (komplettN > 0) text("Achtung: $komplettN Bilder/Videos werden in ALLEN Ordnern entfernt (auch die letzte Kopie).", 4)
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
        if (stufe == 2 && letzterRang.size > 1) button("Bevorzugten Ordner wechseln", false, 14) { bevorzugtWechseln() }
        button("Bilder ansehen / Auswahl ändern", false, 14) { seite = 0; ansicht = "bilder"; show() }
        button("Nach „${Aufraeumen.ZIEL}“ verschieben (auf dem Handy)", true) { verschiebenFragen() }
        button("Nur beim Export weglassen (Handy bleibt unverändert)") {
            val namen = betroffen().filter { it !in ausnahmen }.map { "Dateien/" + it.relativeTo(Dateien.basis()).path }
            if (namen.isEmpty()) return@button
            Auswahl.ausgeschlossen.addAll(namen)
            AlertDialog.Builder(this).setMessage("${namen.size} Dateien kommen beim nächsten Export nicht in die ZIP. Auf dem Handy bleibt alles, wie es ist.")
                .setPositiveButton("OK", null).show()
        }
        button("Abbrechen, andere Ordner wählen") { AufraeumService.gruppen = null; ansicht = "ordner"; show() }
    }

    private fun bilder() {
        imGrid = true
        val alle = betroffen()
        val bleibt = HashMap<File, File>()
        val komplett = HashSet<File>()
        for (g in AufraeumService.gruppen.orEmpty()) {
            if (g.auchBehalten) { komplett.add(g.behalten); komplett.addAll(g.weg) }
            else (g.weg + g.intern).forEach { bleibt[it] = g.behalten }
        }
        val root = Raster.root(this)
        val info = Ui.text(this, "", 15f, Ui.GOLD, true)
        fun aktual() {
            val an = alle.filter { it !in ausnahmen }
            info.text = "${an.size} von ${alle.size} markiert (${Dateien.gb(an.sumOf { it.length() })})"
        }
        aktual()
        root.addView(info)
        root.addView(Ui.text(this, "Rot mit ✕ = wird aussortiert. Antippen schaltet um, langer Druck zeigt die Kopie, die bleibt.", 11f, Ui.INK, false))
        root.addView(Raster.zeile(this,
            Raster.knopf(this, "Jetzt aussortieren", true) { verschiebenFragen() },
            Raster.knopf(this, "Zurück zur Übersicht", false) { ansicht = "uebersicht"; show() }))
        root.addView(Raster.zeile(this,
            Raster.knopf(this, "Alle markieren", false) { ausnahmen.clear(); aktual(); show() },
            Raster.knopf(this, "Keine markieren", false) { ausnahmen.addAll(alle); aktual(); show() }))
        val raster = Raster(this, alle, { it !in ausnahmen }, Color.parseColor("#C62828"),
            { (if (it !in ausnahmen) "✕ " else "") + it.name },
            { f -> if (f in komplett) "Alle Kopien werden entfernt" else bleibt[f]?.let { "Bleibt: " + it.relativeTo(Dateien.basis()).path } },
            { f -> if (!ausnahmen.remove(f)) ausnahmen.add(f); aktual() },
            { f ->
                val kept = bleibt[f]
                if (kept != null) {
                    val v = ImageView(this).apply { adjustViewBounds = true }
                    Raster.pool.execute { val b = Raster.vorschau(kept); runOnUiThread { v.setImageBitmap(b) } }
                    AlertDialog.Builder(this).setTitle("Bleibt hier").setMessage(kept.relativeTo(Dateien.basis()).path)
                        .setView(v).setPositiveButton("OK", null).show()
                }
            })
        root.addView(raster.view, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f).apply { topMargin = Ui.dp(this@AufraeumActivity, 6) })
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (ansicht) {
            "bilder" -> { ansicht = "uebersicht"; show() }
            "ordnerAnsicht" -> { AufraeumService.detail = null; ansicht = "ordner"; show() }
            "uebersicht" -> { AufraeumService.gruppen = null; ansicht = if (stufe == 0) "start" else "ordner"; show() }
            "ordner" -> { stufe = 0; ansicht = "start"; show() }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }
}
