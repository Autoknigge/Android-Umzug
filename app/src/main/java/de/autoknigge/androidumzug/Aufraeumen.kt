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
    class Gruppe(val behalten: File, val weg: List<File>, val intern: List<File>, val auchBehalten: Boolean = false)

    /** Geschützte Ordner (nie angefasst) und bewusste Ordnerpaare (Kopien sind gewollt). Dauerhaft gemerkt. */
    @Volatile var geschuetzt: Set<String> = emptySet()
    @Volatile var paare: Set<String> = emptySet()

    private fun prefs(c: Context) = c.getSharedPreferences("aufraeumen", Context.MODE_PRIVATE)

    fun laden(c: Context) {
        geschuetzt = prefs(c).getString("geschuetzt", "")!!.split('\n').filter { it.isNotEmpty() }.toSet()
        paare = prefs(c).getString("paare", "")!!.split('\n').filter { it.isNotEmpty() }.toSet()
    }

    fun setzeSchutz(c: Context, ordner: Collection<String>) {
        geschuetzt = ordner.toSet()
        prefs(c).edit().putString("geschuetzt", geschuetzt.joinToString("\n")).apply()
    }

    fun setzePaare(c: Context, neu: Collection<String>) {
        paare = neu.toSet()
        prefs(c).edit().putString("paare", paare.joinToString("\n")).apply()
    }

    fun paarSchluessel(a: String, b: String) = listOf(a, b).sorted().joinToString("\t")
    fun bewusst(a: String, b: String) = paarSchluessel(a, b) in paare

    private fun geschuetztF(f: File) = relativ(f.parentFile!!).ifEmpty { "." } in geschuetzt

    /** Alle Dateien aller Typen (relativer Pfad, Größe) für die Ordnerauswahl zum Schützen, damit auch Unterordner ohne Fotos auftauchen. */
    fun medienListe(): List<Pair<String, Long>> {
        val base = Dateien.basis()
        val skip = listOf("Android", "WhatsApp", "WhatsApp Business", ZIEL).map { File(base, it) }.toSet()
        val out = ArrayList<Pair<String, Long>>()
        fun walk(dir: File) {
            for (f in dir.listFiles() ?: return) {
                if (f in skip || f.name.startsWith(".") || java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) walk(f) else if (f.isFile) out.add(relativ(f).replace(File.separatorChar, '/') to f.length())
            }
        }
        walk(base)
        return out
    }

    private fun relativ(f: File) = f.relativeTo(Dateien.basis()).path

    private fun istMedium(f: File) = f.isFile && f.length() > 0 && f.extension.lowercase() in medien

    /** intern: überzählige Kopien im Ordner selbst; mit: Dateien, die auch in anderen Ordnern liegen (je Partnerordner). */
    class Info(val intern: Int, val woanders: Int, val mit: Map<String, Int>)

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
        laden(c)
        val base = Dateien.basis()
        val skip = listOf("Android", "WhatsApp", "WhatsApp Business", ZIEL).map { File(base, it) }.toSet()
        val alle = ArrayList<File>()
        fun walk(dir: File) {
            for (f in dir.listFiles() ?: return) {
                if (f in skip || f.name.startsWith(".") || java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) walk(f) else if (istMedium(f) && !geschuetztF(f)) alle.add(f)
            }
        }
        progress("Ordner werden durchsucht …")
        walk(base)
        val bekannt = cacheLaden(c)
        val kandidaten = alle.groupBy { it.length() }.values.filter { it.size > 1 }
        val gesamt = kandidaten.sumOf { it.size }
        val t0 = System.currentTimeMillis()
        var n = 0
        val intern = HashMap<String, Int>()
        val woanders = HashMap<String, Int>()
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
                val proOrdner = g.groupBy { ordnerVon(it) }
                for ((o, files) in proOrdner) {
                    val partner = proOrdner.keys.filter { it != o && !bewusst(o, it) }
                    if (partner.isNotEmpty()) woanders[o] = (woanders[o] ?: 0) + files.size
                    if (files.size > 1) intern[o] = (intern[o] ?: 0) + files.size - 1
                    for (p in partner) {
                        val m = mit.getOrPut(o) { HashMap() }
                        m[p] = (m[p] ?: 0) + files.size
                    }
                }
            }
        }
        return (intern.keys + mit.keys).associateWith { Info(intern[it] ?: 0, woanders[it] ?: 0, mit[it].orEmpty()) }.toSortedMap()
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

    /** [rang]: Ordner in der Reihenfolge, in der behalten wird. nurIntern: nur Doppelte innerhalb jedes Ordners. */
    fun suchen(c: Context, rang: List<String>, nurIntern: Boolean, abbruch: () -> Boolean, progress: (String) -> Unit): List<Gruppe>? {
        laden(c)
        val base = Dateien.basis()
        val bekannt = cacheLaden(c)
        val dateien = rang.flatMap { o ->
            (if (o == ".") base else File(base, o)).listFiles().orEmpty().filter { istMedium(it) && !geschuetztF(it) }
        }
        val kandidaten = (if (nurIntern) dateien.groupBy { it.parentFile to it.length() } else dateien.groupBy { it.length() })
            .values.filter { it.size > 1 }
        val gesamt = kandidaten.sumOf { it.size }
        val t0 = System.currentTimeMillis()
        var n = 0
        val groups = ArrayList<Gruppe>()
        for (same in kandidaten) {
            val nachHash = HashMap<String, MutableList<File>>()
            for (f in same) {
                if (abbruch()) return null
                summe(c, f, bekannt)?.let { nachHash.getOrPut(it) { ArrayList() }.add(f) }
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

    private fun ordnerVon(f: File) = relativ(f.parentFile!!).ifEmpty { "." }

    /** Doppelte Dateien aller Typen (ab 100 KB), große zuerst. Je Gruppe steht das Original an erster Stelle. */
    fun alleDoppelten(c: Context, abbruch: () -> Boolean, progress: (String) -> Unit): List<List<File>>? {
        laden(c)
        val base = Dateien.basis()
        val skip = listOf("Android", "WhatsApp", "WhatsApp Business", ZIEL).map { File(base, it) }.toSet()
        val alle = ArrayList<File>()
        fun walk(dir: File) {
            for (f in dir.listFiles() ?: return) {
                if (f in skip || f.name.startsWith(".") || java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) walk(f)
                else if (f.length() >= 100_000 && !geschuetztF(f) && !(f.name.startsWith("AndroidUmzug_") && f.name.endsWith(".zip"))) alle.add(f)
            }
        }
        progress("Dateien werden gesucht …")
        walk(base)
        val bekannt = cacheLaden(c)
        val kandidaten = alle.groupBy { it.length() }.values.filter { it.size > 1 }
        val gesamt = kandidaten.sumOf { it.size }
        val t0 = System.currentTimeMillis()
        var n = 0
        val out = ArrayList<List<File>>()
        for (same in kandidaten) {
            val nachHash = HashMap<String, MutableList<File>>()
            for (f in same) {
                if (abbruch()) return null
                summe(c, f, bekannt)?.let { nachHash.getOrPut(it) { ArrayList() }.add(f) }
                if (++n % 10 == 0) progress("$n von $gesamt Dateien verglichen${rest(t0, n, gesamt)}")
            }
            for (g in nachHash.values.filter { it.size > 1 }) {
                // Ordnerpaare mit gewollten Kopien bleiben außen vor
                val ordner = g.map { ordnerVon(it) }
                val rest = g.filterIndexed { i, _ -> ordner.indices.none { j -> j != i && ordner[j] != ordner[i] && bewusst(ordner[i], ordner[j]) } }
                if (rest.size > 1) out.add(aelteste(rest))
            }
        }
        return out.sortedByDescending { it[0].length() }
    }

    /** woanders: Kopien in anderen Ordnern; selben: weitere Kopien im selben Ordner. */
    class Treffer(val datei: File, val woanders: List<File>, val selben: List<File>)
    class Detail(val ordner: String, val treffer: List<Treffer>, val gruppen: List<List<File>>)

    /** Alle Doppelten eines Ordners samt Fundort der Kopien. */
    fun detail(c: Context, ordner: String, abbruch: () -> Boolean, progress: (String) -> Unit): Detail? {
        laden(c)
        val base = Dateien.basis()
        val skip = listOf("Android", "WhatsApp", "WhatsApp Business", ZIEL).map { File(base, it) }.toSet()
        val alle = ArrayList<File>()
        fun walk(dir: File) {
            for (f in dir.listFiles() ?: return) {
                if (f in skip || f.name.startsWith(".") || java.nio.file.Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) walk(f) else if (istMedium(f) && !geschuetztF(f)) alle.add(f)
            }
        }
        progress("Ordner werden durchsucht …")
        walk(base)
        val groessen = alle.filter { ordnerVon(it) == ordner }.map { it.length() }.toSet()
        val bekannt = cacheLaden(c)
        val kandidaten = alle.filter { it.length() in groessen }.groupBy { it.length() }.values.filter { it.size > 1 }
        val gesamt = kandidaten.sumOf { it.size }
        val t0 = System.currentTimeMillis()
        var n = 0
        val gruppen = ArrayList<List<File>>()
        for (same in kandidaten) {
            val nachHash = HashMap<String, MutableList<File>>()
            for (f in same) {
                if (abbruch()) return null
                summe(c, f, bekannt)?.let { nachHash.getOrPut(it) { ArrayList() }.add(f) }
                if (++n % 10 == 0) progress("$n von $gesamt Dateien verglichen${rest(t0, n, gesamt)}")
            }
            nachHash.values.filter { g -> g.size > 1 && g.any { ordnerVon(it) == ordner } }
                .map { g -> g.filter { ordnerVon(it) == ordner || !bewusst(ordner, ordnerVon(it)) } }
                .filter { g -> g.size > 1 && g.any { ordnerVon(it) == ordner } }
                .forEach { gruppen.add(it) }
        }
        val treffer = gruppen.flatMap { g ->
            g.filter { ordnerVon(it) == ordner }.map { f ->
                Treffer(f, g.filter { ordnerVon(it) != ordner }, g.filter { it != f && ordnerVon(it) == ordner })
            }
        }.sortedBy { it.datei.name }
        return Detail(ordner, treffer, gruppen)
    }

    private fun aelteste(l: List<File>) = l.sortedWith(compareBy({ it.lastModified() }, { it.name.length }, { it.name }))

    /** Dateien in diesem Ordner bleiben, Kopien in anderen Ordnern werden aussortiert. */
    fun behaltenHier(d: Detail): List<Gruppe> = d.gruppen.mapNotNull { g ->
        val hier = aelteste(g.filter { ordnerVon(it) == d.ordner })
        val ander = g.filter { ordnerVon(it) != d.ordner }
        if (hier.isEmpty() || ander.isEmpty()) null else Gruppe(hier[0], ander, hier.drop(1))
    }

    /** Dateien aus diesem Ordner werden aussortiert, je eine Kopie in einem anderen Ordner bleibt. */
    fun aussortierenHier(d: Detail): List<Gruppe> = d.gruppen.mapNotNull { g ->
        val hier = g.filter { ordnerVon(it) == d.ordner }
        val ander = aelteste(g.filter { ordnerVon(it) != d.ordner })
        if (hier.isEmpty() || ander.isEmpty()) null else Gruppe(ander[0], hier, emptyList())
    }

    /** Gleiche Gruppen mit neuer Rangfolge, ohne erneute Prüfung. */
    fun neuSortieren(groups: List<Gruppe>, rang: List<String>): List<Gruppe> = groups.map { g ->
        val alle = listOf(g.behalten) + g.weg + g.intern
        fun platz(f: File) = rang.indexOf(relativ(f.parentFile!!).ifEmpty { "." })
        val sorted = alle.sortedWith(compareBy({ platz(it) }, { it.lastModified() }, { it.name.length }, { it.name }))
        val keep = sorted[0]
        val (intern, weg) = sorted.drop(1).partition { it.parentFile == keep.parentFile }
        Gruppe(keep, weg, intern)
    }

    /** Dateien im Ordner „Aussortiert“. */
    fun inhalt(): List<File> {
        val out = ArrayList<File>()
        fun walk(d: File) {
            for (f in d.listFiles() ?: return) if (f.isDirectory) walk(f) else if (f.name != ".nomedia") out.add(f)
        }
        walk(File(Dateien.basis(), ZIEL))
        return out.sortedBy { it.path }
    }

    private fun eintraege(c: Context): Map<String, String> {
        val m = HashMap<String, String>()
        val log = File(c.filesDir, "verschoben.tsv")
        if (log.exists()) log.forEachLine { l -> l.split('\t').takeIf { it.size == 2 }?.let { m[it[1]] = it[0] } }
        return m
    }

    private fun protokollKuerzen(c: Context, erledigt: Set<String>) {
        val log = File(c.filesDir, "verschoben.tsv")
        if (!log.exists()) return
        val rest = log.readLines().filter { l -> l.split('\t').getOrNull(1) !in erledigt }
        if (rest.isEmpty()) log.delete() else log.writeText(rest.joinToString("\n", postfix = "\n"))
    }

    fun zuruecklegen(c: Context, files: List<File>): String {
        val ziel = File(Dateien.basis(), ZIEL)
        val alt = eintraege(c)
        val erledigt = HashSet<String>()
        val scans = ArrayList<String>()
        var rest = 0
        for (f in files) {
            val nach = File(alt[f.path] ?: File(Dateien.basis(), f.relativeTo(ziel).path).path)
            nach.parentFile?.mkdirs()
            if (f.isFile && !nach.exists() && f.renameTo(nach)) {
                erledigt.add(f.path)
                scans.add(nach.path)
            } else rest++
        }
        protokollKuerzen(c, erledigt)
        scan(c, scans)
        leereOrdner(ziel)
        return "${erledigt.size} Dateien zurückgelegt." + if (rest > 0) "\n$rest nicht möglich (Platz am alten Ort belegt)." else ""
    }

    fun loeschen(c: Context, files: List<File>): String {
        var n = 0
        var bytes = 0L
        val erledigt = HashSet<String>()
        for (f in files) {
            val size = f.length()
            if (f.delete()) {
                n++
                bytes += size
                erledigt.add(f.path)
            }
        }
        protokollKuerzen(c, erledigt)
        leereOrdner(File(Dateien.basis(), ZIEL))
        return "$n Dateien endgültig gelöscht, ${Dateien.gb(bytes)} frei."
    }

    private fun leereOrdner(d: File) {
        for (f in d.listFiles().orEmpty()) if (f.isDirectory) {
            leereOrdner(f)
            f.delete() // nur wenn leer
        }
    }

    private fun protokoll(c: Context) = File(c.filesDir, "verschoben.tsv")

    fun scan(c: Context, paths: List<String>) {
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
            for (f in g.weg + (if (mitIntern) g.intern else emptyList()) + (if (g.auchBehalten) listOf(g.behalten) else emptyList())) {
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
