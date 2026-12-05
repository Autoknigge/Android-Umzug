package de.autoknigge.androidumzug

import android.content.Context
import android.net.Uri
import android.provider.CalendarContract.Events
import net.lingala.zip4j.io.inputstream.ZipInputStream
import org.json.JSONArray
import java.io.File

/** Was aus der Sicherung ist auf diesem Handy angekommen? */
object Vergleich {
    fun pruefen(c: Context, zips: List<Uri>, password: CharArray?): String {
        val out = StringBuilder()
        var manifest: String? = null
        var datenZip: Uri? = null
        var termine: String? = null
        for (uri in zips) {
            ZipInputStream(c.contentResolver.openInputStream(uri)!!, password).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    when (e.fileName) {
                        "Manifest.tsv" -> manifest = z.readBytes().toString(Charsets.UTF_8)
                        "Kontakte/kontakte.json" -> datenZip = uri
                        "Kalender/termine.json" -> termine = z.readBytes().toString(Charsets.UTF_8)
                    }
                }
            }
        }
        val m = manifest
        if (m == null) out.appendLine("Dateien: keine Dateiliste gefunden (die ZIP mit „Daten“ bzw. die neue Einzel-ZIP wählen).")
        else {
            val vorhanden = Dateien.sammeln(c, true, true, null).map { it.name.substringAfterLast('/') + "|" + it.size }.toHashSet()
            var da = 0
            val fehlt = ArrayList<String>()
            var extern = 0
            for (line in m.lineSequence().filter { it.isNotEmpty() }) {
                val name = line.substringBeforeLast('\t')
                val size = line.substringAfterLast('\t').toLong()
                val direkt = name.startsWith("Dateien/") && File(Dateien.basis(), name.removePrefix("Dateien/")).length() == size
                if (direkt || name.substringAfterLast('/') + "|" + size in vorhanden) da++
                else {
                    fehlt.add(name)
                    if (name.startsWith("Weitere_Ordner/")) extern++
                }
            }
            out.appendLine("Dateien angekommen: $da, nicht gefunden: ${fehlt.size}")
            if (extern > 0) out.appendLine("Davon aus zusätzlichen Ordnern (SD-Karte nicht durchsucht): $extern")
            fehlt.take(20).forEach { out.appendLine("• $it") }
        }
        out.appendLine()
        val k = datenZip
        if (k != null) {
            val roh = c.contentResolver.openInputStream(k)!!.use { Abgleich.lesen(it, password) }
            val plan = Abgleich.planen(c, roh, Abgleich.quellen(roh).associate { it to null })
            val offen = plan.faelle.filter { it.neu.isNotEmpty() }
            out.appendLine("Kontakte fehlen ganz: ${plan.neu.size}, mit fehlenden Angaben: ${offen.size}")
            plan.neu.take(15).forEach { out.appendLine("• ${it.name}") }
            offen.take(15).forEach { out.appendLine("• ${it.zip.name}: ${it.neu.size} Angaben") }
        } else out.appendLine("Kontakte: nicht in den gewählten ZIPs.")
        termine?.let { text ->
            val jetzt = Daten.rows(c, Events.CONTENT_URI, "${Events.DELETED}=0")
                .map { it.optString(Events.TITLE) + "|" + it.optLong(Events.DTSTART) }.toHashSet()
            val a = JSONArray(text)
            val fehlt = (0 until a.length()).map { a.getJSONObject(it) }
                .count { it.optInt(Events.DELETED) == 0 && it.optString(Events.TITLE) + "|" + it.optLong(Events.DTSTART) !in jetzt }
            out.appendLine().appendLine("Termine nicht gefunden (inkl. Feiertage/Geburtstage): $fehlt")
        }
        return out.toString()
    }
}
