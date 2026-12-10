package de.autoknigge.androidumzug

import android.content.Context
import android.net.Uri
import net.lingala.zip4j.io.inputstream.ZipInputStream
import java.io.File

/**
 * Fotos, Videos und andere Dateien aus der ZIP zurück in den Gerätespeicher legen.
 * Es wird nie etwas überschrieben oder gelöscht: Gleiche Dateien werden übersprungen,
 * abweichende bekommen den Zusatz "(aus Sicherung)".
 */
object DateienZurueck {
    private val whatsapp = listOf("Android/media/com.whatsapp", "WhatsApp", "WhatsApp Business")

    private fun istWhatsapp(rel: String) = whatsapp.any { rel == it || rel.startsWith("$it/") || rel.startsWith("$it.") }

    private fun frei(ziel: File): File {
        val name = ziel.nameWithoutExtension
        val ext = ziel.extension.let { if (it.isEmpty()) "" else ".$it" }
        var n = 0
        while (true) {
            val kandidat = File(ziel.parentFile, "$name (aus Sicherung${if (n == 0) "" else " $n"})$ext")
            if (!kandidat.exists()) return kandidat
            n++
        }
    }

    /** Schlüssel für den Ordnerbaum: Pfad ohne "Dateien/"; null = nicht im Baum (WhatsApp, Sonstiges). */
    private fun schluessel(name: String): String? = when {
        name.startsWith("Dateien/") -> name.removePrefix("Dateien/")
        name.startsWith("Weitere_Ordner/") -> name
        else -> null
    }

    /** Liest nur die Dateiliste der ZIP(s) für die Ordnerauswahl (ohne WhatsApp). */
    fun liste(c: Context, zips: List<Uri>, password: CharArray?): Pair<List<Pair<String, Long>>, List<Pair<String, Long>>> {
        val out = ArrayList<Pair<String, Long>>()
        for (uri in zips) {
            val teil = ArrayList<Pair<String, Long>>()
            var ok = false
            try {
                c.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    val zf = net.lingala.zip4j.ZipFile(File("/proc/self/fd/${pfd.fd}"))
                    for (h in zf.fileHeaders) if (!h.isDirectory) schluessel(h.fileName)?.let { teil.add(it to h.uncompressedSize) }
                    ok = true
                }
            } catch (e: Exception) {
                teil.clear()
            }
            if (!ok) {
                ZipInputStream(c.contentResolver.openInputStream(uri)!!, password).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (!e.isDirectory) schluessel(e.fileName)?.let { teil.add(it to e.uncompressedSize) }
                    }
                }
            }
            out.addAll(teil)
        }
        val (wa, rest) = out.partition { istWhatsapp(it.first) }
        return rest to wa
    }

    fun zurueck(c: Context, zips: List<Uri>, password: CharArray?, mitWhatsapp: Boolean, mitDateien: Boolean, baum: Baum?, baumWa: Baum?, progress: (String) -> Unit): String {
        val basis = Dateien.basis().canonicalFile
        var neu = 0
        var gleich = 0
        var abweichend = 0
        var fehler = 0
        var uebersprungen = 0
        var bytes = 0L
        zips.forEachIndexed { i, uri ->
            ZipInputStream(c.contentResolver.openInputStream(uri)!!, password).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.fileName
                    val rel = when {
                        name.startsWith("Dateien/") -> name.removePrefix("Dateien/")
                        name.startsWith("Weitere_Ordner/") -> "Wiederhergestellt/$name"
                        else -> continue
                    }
                    val wa = name.startsWith("Dateien/") && istWhatsapp(rel)
                    if (wa && !mitWhatsapp || !wa && !mitDateien) { uebersprungen++; continue }
                    val bm = if (wa) baumWa else baum
                    if (bm != null) {
                        val key = schluessel(name)
                        if (key != null && !bm.an(bm.ordnerVon(key))) { uebersprungen++; continue }
                    }
                    // Pfad prüfen: nichts außerhalb des Gerätespeichers schreiben
                    val ziel = File(basis, rel).canonicalFile
                    if (!ziel.path.startsWith(basis.path + File.separator)) { fehler++; continue }
                    try {
                        if (ziel.exists()) {
                            if (ziel.length() == e.uncompressedSize) { gleich++; continue }
                            abweichend++
                        }
                        val endziel = if (ziel.exists()) frei(ziel) else ziel
                        endziel.parentFile?.mkdirs()
                        val teil = File(endziel.parentFile, endziel.name + ".teil")
                        teil.outputStream().use { out -> z.copyTo(out, 65536) }
                        if (!teil.renameTo(endziel)) { teil.delete(); throw IllegalStateException("Umbenennen") }
                        val zeit = e.lastModifiedTimeEpoch
                        if (zeit > 0) endziel.setLastModified(zeit)
                        neu++
                        bytes += endziel.length()
                    } catch (x: Exception) {
                        fehler++
                    }
                    if ((neu + gleich) % 20 == 0) progress("ZIP ${i + 1} von ${zips.size}: $neu Dateien zurückgelegt …")
                }
            }
        }
        return "Zurückgelegt: $neu Dateien (${Dateien.gb(bytes)})\nSchon vorhanden (gleich): $gleich\n" +
            "Abweichend, daneben gelegt „(aus Sicherung)“: $abweichend\nNicht gewählt: $uebersprungen\nFehler: $fehler\n\n" +
            "Gelöscht oder überschrieben wurde nichts."
    }
}
