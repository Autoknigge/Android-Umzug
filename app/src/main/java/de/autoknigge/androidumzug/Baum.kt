package de.autoknigge.androidumzug

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import java.util.TreeMap

/** Ein Ordner mit Unterordnern und den Größen seiner Dateien. */
class Knoten(val name: String, val pfad: String) {
    val kinder = TreeMap<String, Knoten>(String.CASE_INSENSITIVE_ORDER)
    var eigeneBytes = 0L
    var eigeneAnzahl = 0
    var bytes = 0L
    var anzahl = 0
}

/** Ordnerbaum mit Auswahl. [aus] enthält genau die abgewählten Ordner (ohne Unterordner-Vererbung). */
class Baum(val titel: String, val unter: String) {
    var wurzel = Knoten("", "")
    val aus = HashSet<String>()
    var abschluss: () -> Unit = {}
    /** Ordner, die immer dabei sein müssen (nicht abwählbar). */
    var fest: (String) -> Boolean = { false }
    /** Kurze Erklärung zu einem Ordnernamen (oder null). */
    var erklaerung: (String) -> String? = { null }
    /** Text für den Knopf "ganz abwählen"; null = Knopf gibt es nicht. */
    var abwahlText: String? = null
    /** Gesetzt, wenn der Nutzer den ganzen Bereich abgewählt hat. */
    var nichts = false

    /** Dateipfade (mit '/') samt Größe. */
    fun bauen(dateien: List<Pair<String, Long>>) {
        wurzel = Knoten("", "")
        for ((pfad, size) in dateien) {
            var k = wurzel
            val teile = pfad.split('/')
            var p = ""
            for (i in 0 until teile.size - 1) {
                p = if (p.isEmpty()) teile[i] else p + "/" + teile[i]
                k = k.kinder.getOrPut(teile[i]) { Knoten(teile[i], p) }
            }
            k.eigeneBytes += size
            k.eigeneAnzahl++
        }
        summe(wurzel)
    }

    private fun summe(k: Knoten) {
        k.bytes = k.eigeneBytes
        k.anzahl = k.eigeneAnzahl
        for (c in k.kinder.values) { summe(c); k.bytes += c.bytes; k.anzahl += c.anzahl }
    }

    fun an(ordner: String) = fest(ordner) || ordner !in aus
    fun ordnerVon(pfad: String) = pfad.substringBeforeLast('/', "")

    fun setze(k: Knoten, an: Boolean) {
        if (an || fest(k.pfad)) aus.remove(k.pfad) else aus.add(k.pfad)
        k.kinder.values.forEach { setze(it, an) }
    }

    fun irgendeinAn(k: Knoten = wurzel): Boolean =
        (k.eigeneAnzahl > 0 && an(k.pfad)) || k.kinder.values.any { irgendeinAn(it) }

    /** Wie viele Dateien/Bytes in den noch angehakten Ordnern liegen. */
    fun gewaehlt(k: Knoten = wurzel): Pair<Int, Long> {
        var n = if (an(k.pfad)) k.eigeneAnzahl else 0
        var b = if (an(k.pfad)) k.eigeneBytes else 0L
        for (c in k.kinder.values) { val (cn, cb) = gewaehlt(c); n += cn; b += cb }
        return n to b
    }

    fun allePfade(k: Knoten = wurzel): List<String> = listOf(k.pfad) + k.kinder.values.flatMap { allePfade(it) }

    fun teilweise(k: Knoten): Boolean = k.kinder.values.any { !an(it.pfad) || teilweise(it) }
}

object Baeume {
    val export = Baum("Welche Ordner sichern?", "Abgehakte Ordner kommen in die ZIP.")
    val restore = Baum("Welche Ordner zurücklegen?", "Abgehakte Ordner werden aus der ZIP zurückgelegt.")
    val schutz = Baum("Welche Ordner schützen?", "Angehakte Ordner werden nie angefasst. Mit ▸ klappst du Unterordner auf.")
    private fun waErklaerung(n: String): String? = when (n.lowercase()) {
        "databases" -> "Chatverläufe (Pflicht, sonst gehen die Chats verloren)"
        "backups" -> "Chat-Sicherungen von WhatsApp (Pflicht)"
        "media" -> "Alles, was in Chats gesendet/empfangen wurde"
        "whatsapp images" -> "Empfangene und gesendete Fotos"
        "whatsapp video" -> "Empfangene und gesendete Videos"
        "whatsapp audio" -> "Empfangene Audiodateien"
        "whatsapp voice notes" -> "Sprachnachrichten"
        "whatsapp documents" -> "PDFs und andere Dokumente aus Chats"
        "whatsapp animated gifs" -> "GIFs aus Chats"
        "whatsapp stickers" -> "Sticker"
        "whatsapp profile photos" -> "Profilbilder von Kontakten"
        "whatsapp video notes" -> "Kurze Videonachrichten"
        "sent" -> "Von dir verschickt"
        "private" -> "Empfangen, nicht in der Galerie sichtbar"
        ".statuses" -> "Status-Meldungen (nur kurz sichtbar)"
        ".shared" -> "Zwischenkopien von Dateien, die du aus anderen Apps in WhatsApp geteilt hast. Die Originale liegen woanders, kann man weglassen."
        "whatsapp", "com.whatsapp" -> "WhatsApp-Hauptordner"
        "whatsapp business", "com.whatsapp.w4b" -> "WhatsApp-Business-Hauptordner"
        else -> null
    }
    private fun waFest(o: String) = o.split('/').any { it.equals("Databases", true) || it.equals("Backups", true) }
    val whatsapp = Baum("WhatsApp: Welche Ordner sichern?", "Chat-Backups sind immer dabei, sonst gehen die Chats verloren.").also { it.fest = { o -> waFest(o) }; it.erklaerung = { n -> waErklaerung(n) }; it.abwahlText = "WhatsApp gar nicht sichern" }
    val restoreWa = Baum("WhatsApp: Welche Ordner zurücklegen?", "Chat-Backups sind immer dabei.").also { it.fest = { o -> waFest(o) }; it.erklaerung = { n -> waErklaerung(n) } }
    var aktiv: Baum? = null
}

class OrdnerAuswahlActivity : AdActivity() {
    private lateinit var box: LinearLayout
    private lateinit var summe: android.widget.TextView
    private val offen = HashSet<String>()
    private var baum: Baum? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = Baeume.aktiv
        if (b == null) { finish(); return }
        baum = b
        val (_, root) = Ui.screen(this)
        root.addView(Ui.header(this, b.titel, b.unter, Ui.KOPF))
        summe = Ui.text(this, "", 14f, Ui.GOLD, true)
        root.addView(summe, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = Ui.dp(this@OrdnerAuswahlActivity, 12) })
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(box, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = Ui.dp(this@OrdnerAuswahlActivity, 8) })
        val zeile = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val lp = { LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { setMargins(Ui.dp(this@OrdnerAuswahlActivity, 3), 0, Ui.dp(this@OrdnerAuswahlActivity, 3), 0) } }
        zeile.addView(Ui.button(this, "Alle", false) { b.aus.clear(); zeigen() }, lp())
        zeile.addView(Ui.button(this, "Keine", false) { b.setze(b.wurzel, false); zeigen() }, lp())
        root.addView(zeile, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = Ui.dp(this@OrdnerAuswahlActivity, 8) })
        root.addView(Ui.button(this, "Fertig", true) {
            b.nichts = false
            val fertig = b.abschluss
            finish()
            fertig()
        }, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = Ui.dp(this@OrdnerAuswahlActivity, 10) })
        if (b.erklaerung("media") != null) offen.addAll(b.allePfade())
        b.abwahlText?.let { t ->
            root.addView(Ui.button(this, t, false) {
                b.nichts = true
                val fertig = b.abschluss
                finish()
                fertig()
            }, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = Ui.dp(this@OrdnerAuswahlActivity, 10) })
        }
        zeigen()
    }

    private fun zeigen() {
        val b = baum ?: return
        box.removeAllViews()
        val w = b.wurzel
        // Ketten aus lauter Ordnern mit nur einem Unterordner (z. B. Android/media/com.whatsapp) überspringen
        var start = w
        while (start.eigeneAnzahl == 0 && start.kinder.size == 1) start = start.kinder.values.first()
        if (start !== w) box.addView(Ui.text(this, "Ordner: ${start.pfad}", 13f, Ui.MUTED, false),
            LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { bottomMargin = Ui.dp(this@OrdnerAuswahlActivity, 6) })
        if (start === w && w.eigeneAnzahl > 0) zeile(b, w, 0, "Dateien direkt im Hauptordner")
        if (start !== w && start.eigeneAnzahl > 0) zeile(b, start, 0, "Dateien direkt in diesem Ordner")
        start.kinder.values.forEach { baumZeilen(b, it, 0) }
        val (n, bytes) = b.gewaehlt()
        summe.text = "Gewählt: $n von ${b.wurzel.anzahl} Dateien (${Dateien.gb(bytes)})"
    }

    private fun baumZeilen(b: Baum, k: Knoten, tiefe: Int) {
        zeile(b, k, tiefe, k.name)
        if (k.pfad in offen) k.kinder.values.forEach { baumZeilen(b, it, tiefe + 1) }
    }

    private fun zeile(b: Baum, k: Knoten, tiefe: Int, name: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(this@OrdnerAuswahlActivity, 4 + tiefe * 18), 0, 0, 0)
        }
        val hatKinder = k.kinder.isNotEmpty() && k.pfad.isNotEmpty()
        val pfeil = Ui.text(this, if (!hatKinder) "" else if (k.pfad in offen) "▾" else "▸", 20f, Ui.GOLD, true).apply {
            gravity = Gravity.CENTER
            setOnClickListener { if (k.pfad in offen) offen.remove(k.pfad) else offen.add(k.pfad); zeigen() }
        }
        row.addView(pfeil, LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 44)))
        val wurz = k.pfad.isEmpty()
        val teil = if (!wurz && ((an(b, k) && b.teilweise(k)) || (!an(b, k) && b.irgendeinAn(k)))) "  · teils gewählt" else ""
        val cb = CheckBox(this).apply {
            val erkl = if (wurz) null else b.erklaerung(name)?.let { "\n$it" } ?: ""
            text = if (wurz) "$name\n${k.eigeneAnzahl} Dateien, ${Dateien.gb(k.eigeneBytes)}"
                else "$name${erkl ?: ""}\n${k.anzahl} Dateien, ${Dateien.gb(k.bytes)}$teil"
            setTextColor(Ui.INK)
            isChecked = b.an(k.pfad)
            if (b.fest(k.pfad)) { isEnabled = false; text = "${text}  · immer dabei" }
            setOnClickListener {
                if (k.pfad.isEmpty()) { if (isChecked) b.aus.remove("") else b.aus.add("") } else b.setze(k, isChecked)
                zeigen()
            }
        }
        row.addView(cb, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        box.addView(row, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
    }

    private fun an(b: Baum, k: Knoten) = b.an(k.pfad)
}
