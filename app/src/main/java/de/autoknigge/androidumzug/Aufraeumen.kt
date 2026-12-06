package de.autoknigge.androidumzug

import android.content.Context
import android.media.MediaScannerConnection
import java.io.File
import java.security.MessageDigest

/** Doppelte Fotos und Videos in gewählten Ordnern finden und verschieben. Nur interner Speicher. */
object Aufraeumen {
    const val ZIEL = "Aussortiert"
    private val medien = Dateien.bilder + listOf("dng", "mp4", "mov", "3gp", "mkv", "webm", "avi")

    /** weg: in einem niedriger eingestuften Ordner. intern: zweite Kopie im Ordner der behaltenen Datei. */
    class Gruppe(val behalten: File, val weg: List<File>, val intern: List<File>)

    private fun relativ(f: File) = f.relativeTo(Dateien.basis()).path

    private fun istMedium(f: File) = f.isFile && f.length() > 0 && f.extension.lowercase() in medien

    class Info(val anzahl: Int, val mit: Map<String, Int>)

    private fun cacheLaden(c: Context): HashMap<String, String> {
        val bekannt = HashMap<String, String>()
        val cache = File(c.filesDir, "pruefsummen.tsv")
        if (cache.exists()) cache.forEachLine {
            val i = it.lastIndexOf('\t')
            if (i > 0) bekannt[it.substring(0, i)] = it.substring(i + 1)
        }
        return bekannt
    }

    private fun summe(c: Context, f: File, bekannt: HashMap<String, String>): String? {
        val key = "${f.path}\t${f.length()}\t${f.lastModified()}"
        bekannt[key]?.let { return it }
        return try {
            hash(f).also {
                File(c.filesDir, "pruefsummen.tsv").appendText("$key\t$it\n")
                bekannt[key] = it
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Vorsuche: nur Ordner, die Doppelte enthalten, mit Anzahl und Partner-Ordnern. WhatsApp, Android, Aussortiert bleiben außen vor. */
    fun ordner(c: Context, abbruch: () -> Boolean, progress: (String) -> Unit): Map<String, Info>? {
        val base = Dateien.basis()
        val skip = listOf("Android", "WhatsApp", "WhatsApp Business", ZIEL).map { File(base, it) }.toSet()
        val alle = ArrayList<File>()
        fun walk(dir: File) {
            for (f in dir.listFiles() ?: return) {
                if (f in skip || f.name.startsWith(".") || java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) walk(f) else if (istMedium(f)) alle.add(f)
            }
        }
        progress("Ordner werden durchsucht …")
        walk(base)
        val bekannt = cacheLaden(c)
        val kandidaten = alle.groupBy { it.length() }.values.filter { it.size > 1 }
        val gesamt = kandidaten.sumOf { it.size }
        val t0 = System.currentTimeMillis()
        var n = 0
        val anzahl = HashMap<String, Int>()
        val mit = HashMap<String, HashMap<String, Int>>()
        fun ordnerVon(f: File) = relativ(f.parentFile!!).ifEmpty { "." }
        for (same in kandidaten) {
            val nachHash = HashMap<String, MutableList<File>>()
            for (f in same) {
                if (abbruch()) return null
                summe(c, f, bekannt)?.let { nachHash.getOrPut(it) { ArrayList() }.add(f) }
                if (++n % 10 == 0) progress("$n von $gesamt Dateien verglichen${rest(t0, n, gesamt)}")
            }
            for (g in nachHash.values.filter { it.size > 1 }) {
                val ordner = g.map { ordnerVon(it) }
                for (f in g) {
                    val o = ordnerVon(f)
                    anzahl[o] = (anzahl[o] ?: 0) + 1
                    for (p in ordner.distinct().filter { it != o }) {
                        val m = mit.getOrPut(o) { HashMap() }
                        m[p] = (m[p] ?: 0) + 1
                    }
                }
            }
        }
        return anzahl.mapValues { Info(it.value, mit[it.key].orEmpty()) }.toSortedMap()
    }

    private fun rest(start: Long, n: Int, gesamt: Int): String {
        val ms = System.currentTimeMillis() - start
        if (n < 30 || ms < 5000) return ""
        val min = ((gesamt - n) * (ms.toDouble() / n) / 60000).toInt() + 1
        return " · noch ca. $min Min."
    }

    private fun hash(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        f.inputStream().use {
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** [rang]: Ordner in der Reihenfolge, in der behalten wird. Prüfsummen werden laufend gemerkt. */
    fun suchen(c: Context, rang: List<String>, abbruch: () -> Boolean, progress: (String) -> Unit): List<Gruppe>? {
        val base = Dateien.basis()
        val bekannt = cacheLaden(c)
        val dateien = rang.flatMap { o ->
            (if (o == ".") base else File(base, o)).listFiles().orEmpty().filter { istMedium(it) }
        }
        val kandidaten = dateien.groupBy { it.length() }.values.filter { it.size > 1 }
        val gesamt = kandidaten.sumOf { it.size }
        val t0 = System.currentTimeMillis()
        var n = 0
        val groups = ArrayList<Gruppe>()
        for (same in kandidaten) {
            val nachHash = HashMap<String, MutableList<File>>()
            for (f in same) {
                if (abbruch()) return null
                val h = summe(c, f, bekannt)
                if (h != null) nachHash.getOrPut(h) { ArrayList() }.add(f)
                if (++n % 10 == 0) progress("$n von $gesamt Dateien verglichen${rest(t0, n, gesamt)}")
            }
            for (g in nachHash.values.filter { it.size > 1 }) {
                fun platz(f: File) = rang.indexOf(relativ(f.parentFile!!).ifEmpty { "." })
                val sorted = g.sortedWith(compareBy({ platz(it) }, { it.lastModified() }, { it.name.length }, { it.name }))
                val keep = sorted[0]
                val (intern, weg) = sorted.drop(1).partition { it.parentFile == keep.parentFile }
                groups.add(Gruppe(keep, weg, intern))
            }
        }
        return groups
    }

    private fun protokoll(c: Context) = File(c.filesDir, "verschoben.tsv")

    private fun scan(c: Context, paths: List<String>) {
        paths.chunked(200).forEach { MediaScannerConnection.scanFile(c, it.toTypedArray(), null, null) }
    }

    private fun frei(f: File): File {
        var out = f
        var i = 1
        while (out.exists()) out = File(f.parentFile, "${f.nameWithoutExtension}_${i++}.${f.extension}")
        return out
    }

    fun verschieben(c: Context, groups: List<Gruppe>, mitIntern: Boolean, ausnahmen: Set<File>, progress: (String) -> Unit): String {
        val ziel = File(Dateien.basis(), ZIEL)
        ziel.mkdirs()
        File(ziel, ".nomedia").createNewFile() // nicht doppelt in der Galerie zeigen
        var n = 0
        var bytes = 0L
        var fehler = 0
        val scans = ArrayList<String>()
        for (g in groups) {
            // Nur verschieben, wenn die behaltene Datei noch da ist
            if (!g.behalten.isFile) continue
            for (f in g.weg + if (mitIntern) g.intern else emptyList()) {
                if (f in ausnahmen) continue
                val size = f.length()
                if (!f.isFile || size != g.behalten.length()) {
                    fehler++
                    continue
                }
                val neu = frei(File(ziel, relativ(f)))
                neu.parentFile?.mkdirs()
                if (f.renameTo(neu)) {
                    protokoll(c).appendText("${f.path}\t${neu.path}\n")
                    n++
                    bytes += size
                    scans.add(f.path)
                    if (n % 20 == 0) progress("$n Dateien verschoben …")
                } else fehler++
            }
        }
        scan(c, scans)
        return "$n Dateien (${Dateien.gb(bytes)}) nach „$ZIEL“ verschoben." +
            (if (fehler > 0) "\n$fehler nicht verschoben." else "") +
            "\n\nDer Platz wird erst frei, wenn du den Ordner „$ZIEL“ mit einem Dateimanager löschst."
    }

    fun rueckgaengig(c: Context, progress: (String) -> Unit): String {
        val log = protokoll(c)
        if (!log.exists()) return "Nichts rückgängig zu machen."
        var n = 0
        var fehlt = 0
        val scans = ArrayList<String>()
        val rest = ArrayList<String>()
        for (line in log.readLines().asReversed()) {
            val (alt, neu) = line.split('\t').takeIf { it.size == 2 } ?: continue
            val von = File(neu)
            val nach = File(alt)
            if (!von.isFile) {
                fehlt++
                continue
            }
            nach.parentFile?.mkdirs()
            if (!nach.exists() && von.renameTo(nach)) {
                n++
                scans.add(nach.path)
                if (n % 20 == 0) progress("$n Dateien zurückgelegt …")
            } else rest.add(line)
        }
        if (rest.isEmpty()) log.delete() else log.writeText(rest.asReversed().joinToString("\n", postfix = "\n"))
        scan(c, scans)
        return "$n Dateien zurückgelegt." + (if (fehlt > 0) "\n$fehlt inzwischen gelöscht." else "") +
            (if (rest.isNotEmpty()) "\n${rest.size} nicht möglich (Platz belegt)." else "")
    }
}
