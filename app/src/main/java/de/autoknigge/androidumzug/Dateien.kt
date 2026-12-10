package de.autoknigge.androidumzug

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Eine Datei, die in die ZIP kommen kann. */
class Eintrag(
    val gruppe: String, // whatsapp, dateien, ordner
    val name: String,   // Pfad in der ZIP
    val size: Long,
    val zeit: Long,
    val open: () -> InputStream
) {
    val ordner get() = name.substringBeforeLast('/')
    val key get() = "$name\t$size\t$zeit"
}

/** Auswahl des Nutzers, gilt für den nächsten Export. */
object Auswahl {
    val ordner = LinkedHashSet<Uri>()
    val ausgeschlossen = HashSet<String>()
    var duplikate: List<List<Eintrag>> = emptyList()
    var gross: List<Eintrag> = emptyList()
}

object Dateien {
    @Suppress("DEPRECATION")
    fun basis(): File = Environment.getExternalStorageDirectory()

    private val whatsappOrdner = listOf("Android/media/com.whatsapp", "Android/media/com.whatsapp.w4b", "WhatsApp", "WhatsApp Business")
    private val medien = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "dng", "mp4", "mov", "3gp", "mkv", "webm", "avi")
    val bilder = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif")

    private fun eigene(name: String) = name.startsWith("AndroidUmzug_") && name.endsWith(".zip")

    private fun walk(dir: File, gruppe: String, skip: Set<File>, out: MutableList<Eintrag>, report: Report?) {
        val children = dir.listFiles()
        if (children == null) {
            report?.error("Ordner ${dir.relativeTo(basis()).path}")
            return
        }
        for (f in children) {
            if (f in skip || java.nio.file.Files.isSymbolicLink(f.toPath())) continue
            if (f.isDirectory) walk(f, gruppe, skip, out, report)
            else if (!eigene(f.name)) out.add(Eintrag(gruppe, "Dateien/" + f.relativeTo(basis()).path, f.length(), f.lastModified()) { f.inputStream() })
        }
    }

    private fun baum(c: Context, tree: Uri, prefix: String, out: MutableList<Eintrag>, report: Report?) {
        val seen = HashSet<String>()
        fun walk(id: String, path: String) {
            if (!seen.add(id)) return
            val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
                Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
            val cursor = c.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)
            if (cursor == null) {
                report?.error("Ordner $path")
                return
            }
            cursor.use {
                while (it.moveToNext()) {
                    val child = it.getString(0)
                    val name = (it.getString(1) ?: "datei").replace('/', '_')
                    if (it.getString(2) == Document.MIME_TYPE_DIR) walk(child, "$path/$name")
                    else if (!eigene(name)) {
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child)
                        out.add(Eintrag("ordner", "$path/$name", it.getLong(3), it.getLong(4)) { c.contentResolver.openInputStream(uri)!! })
                    }
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), prefix)
    }

    fun sammeln(c: Context, whatsapp: Boolean, dateien: Boolean, report: Report?, filter: Boolean = false): List<Eintrag> {
        val out = ArrayList<Eintrag>()
        val base = basis()
        val wa = whatsappOrdner.map { File(base, it) }
        if (whatsapp) {
            val found = wa.filter { it.isDirectory }
            if (found.isEmpty()) report?.error("Kein WhatsApp-Ordner gefunden")
            found.forEach { walk(it, "whatsapp", emptySet(), out, report) }
        }
        // "Android" enthält gesperrte App-Daten; WhatsApp hat eine eigene Kachel.
        if (dateien) walk(base, "dateien", (wa + File(base, "Android") + File(base, Aufraeumen.ZIEL)).toSet(), out, report)
        Auswahl.ordner.toList().forEachIndexed { i, tree ->
            try {
                baum(c, tree, "Weitere_Ordner/${i + 1}", out, report)
            } catch (e: Exception) {
                report?.error("Zusätzlicher Ordner ${i + 1}: ${e.message}")
            }
        }
        if (filter && (Baeume.export.aus.isNotEmpty() || Baeume.whatsapp.aus.isNotEmpty())) {
            val b = Baeume.export
            val w = Baeume.whatsapp
            val vorher = out.size
            out.removeAll {
                val o = b.ordnerVon(it.name.removePrefix("Dateien/"))
                (it.gruppe == "dateien" && !b.an(o)) || (it.gruppe == "whatsapp" && !w.an(o))
            }
            if (out.size < vorher) report?.add("In der Ordnerauswahl abgewählt: ${vorher - out.size} Dateien")
        }
        return out
    }

    private fun hash(e: Eintrag): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        e.open().use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (x: Exception) {
        null
    }

    /** Inhaltlich identische Fotos und Videos. WhatsApp bleibt außen vor (muss vollständig bleiben). */
    fun duplikate(list: List<Eintrag>, progress: (Int) -> Unit): List<List<Eintrag>> {
        var n = 0
        return list.filter { it.gruppe != "whatsapp" && it.size > 0 && it.name.substringAfterLast('.').lowercase() in medien }
            .groupBy { it.size }.values.filter { it.size > 1 }
            .flatMap { same ->
                same.mapNotNull { e ->
                    if (++n % 20 == 0) progress(n)
                    hash(e)?.let { it to e }
                }.groupBy({ it.first }, { it.second }).values.filter { it.size > 1 }
            }.sortedByDescending { it[0].size }
    }

    /** Vorauswahl: Kamera-Ordner bevorzugt, sonst die älteste Datei. */
    fun bevorzugt(g: List<Eintrag>) = g.firstOrNull { it.name.contains("DCIM/Camera") } ?: g.minBy { it.zeit }

    fun gb(bytes: Long) = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "%.1f MB".format(bytes / 1e6)

    fun speicherBericht(c: Context, list: List<Eintrag>, gewaehlt: Set<String>): String {
        val out = StringBuilder("Größe der gewählten Kacheln:\n")
        var gesamt = 0L
        for ((key, titel) in listOf("whatsapp" to "WhatsApp", "dateien" to "Fotos & Dateien", "ordner" to "Zusätzliche Ordner")) {
            val s = list.filter { it.gruppe == key && it.name !in Auswahl.ausgeschlossen }.sumOf { it.size }
            if (key == "ordner" && s == 0L) continue
            if (key != "ordner" && key !in gewaehlt) continue
            gesamt += s
            out.appendLine("• $titel: ${gb(s)}")
        }
        out.appendLine("• Übrige Kacheln: meist nur wenige MB").appendLine("ZIP höchstens etwa: ${gb(gesamt)}").appendLine()
        out.appendLine("Freier Platz (angeschlossene Speicher):")
        val sm = c.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        for (v in sm.storageVolumes) {
            val dir = if (android.os.Build.VERSION.SDK_INT >= 30) v.directory else if (v.isPrimary) basis() else null
            if (dir == null) continue
            try {
                out.appendLine("• ${v.getDescription(c)}: ${gb(StatFs(dir.path).availableBytes)}")
            } catch (e: Exception) {
                // Speicher nicht lesbar
            }
        }
        val stat = StatFs(basis().path)
        val belegt = stat.totalBytes - stat.availableBytes
        // Belegtes + kurzzeitig ZIP und entpackte Kopie, 25 % Reserve
        val bedarf = ((belegt + gesamt) * 1.25).toLong()
        val stufe = listOf(64L, 128L, 256L, 512L, 1024L).firstOrNull { it * 1_000_000_000 >= bedarf } ?: 2048L
        out.appendLine().appendLine("Neues Handy (Schätzung):")
        out.appendLine("Auf diesem Handy belegt: ${gb(belegt)}")
        out.appendLine("Empfohlen: mindestens $stufe GB Speicher.")
        out.appendLine("Gerechnet mit Platz für die ZIP auf dem neuen Gerät und 25 % Reserve. Entpackst du direkt vom USB-Stick, wird weniger gebraucht.")
        return out.toString()
    }
}
