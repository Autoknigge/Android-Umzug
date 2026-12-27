package de.autoknigge.androidumzug

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Doppelte Dateien aller Typen: Gruppen mit Original, Kopien zum Ankreuzen, große zuerst. */
class DoppelteDateienActivity : AdActivity() {
    private class Zeile(val gruppe: Int, val datei: File?)

    private var gruppen = ArrayList<MutableList<File>>()
    private val markiert = HashSet<File>()
    private var zeilen: List<Zeile> = emptyList()
    private lateinit var info: TextView
    private lateinit var liste: ListView
    private val adapter = object : BaseAdapter() {
        override fun getCount() = zeilen.size
        override fun getItem(i: Int) = zeilen[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, v: View?, parent: ViewGroup?): View = zeileView(zeilen[i])
    }

    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 12).toInt().coerceAtLeast(2048)) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount / 1024
    }

    /** Vorschau: Foto/Video, erste PDF-Seite oder App-Symbol bei APK. */
    private fun vorschau(f: File): android.graphics.Bitmap? = try {
        when (f.extension.lowercase()) {
            "pdf" -> {
                val pfd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    val r = android.graphics.pdf.PdfRenderer(pfd)
                    try {
                        val p = r.openPage(0)
                        try {
                            val w = 300
                            val bmp = android.graphics.Bitmap.createBitmap(w, (w * p.height / p.width.coerceAtLeast(1)).coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            p.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        } finally {
                            p.close()
                        }
                    } finally {
                        r.close()
                    }
                } finally {
                    pfd.close()
                }
            }
            "apk" -> {
                @Suppress("DEPRECATION")
                val info = packageManager.getPackageArchiveInfo(f.path, 0)?.applicationInfo?.also {
                    it.sourceDir = f.path
                    it.publicSourceDir = f.path
                }
                val d = info?.loadIcon(packageManager)
                d?.let { ic ->
                    val bmp = android.graphics.Bitmap.createBitmap(160, 160, android.graphics.Bitmap.Config.ARGB_8888)
                    val cv = android.graphics.Canvas(bmp)
                    ic.setBounds(0, 0, 160, 160)
                    ic.draw(cv)
                    bmp
                }
            }
            in Dateien.bilder, "mp4", "mov", "3gp", "mkv", "webm", "avi" -> Raster.vorschau(f)
            else -> null
        }
    } catch (e: Throwable) {
        null
    }

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun datum(t: Long) = SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(Date(t))

    private fun symbol(f: File) = when (f.extension.lowercase()) {
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "dng" -> "🖼"
        "mp4", "mov", "3gp", "mkv", "webm", "avi" -> "🎞"
        "mp3", "m4a", "aac", "wav", "flac", "ogg", "opus" -> "🎵"
        "pdf" -> "📕"
        "doc", "docx", "odt", "txt", "rtf", "xls", "xlsx", "ods", "ppt", "pptx", "odp" -> "📄"
        "zip", "rar", "7z", "tar", "gz" -> "📦"
        "apk", "aab" -> "📱"
        else -> "📁"
    }

    private fun ordner(f: File) = "/" + f.parentFile!!.relativeTo(Dateien.basis()).path.let { if (it.isEmpty()) "" else "$it/" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AufraeumService.dateiGruppen.orEmpty().forEach { gruppen.add(it.toMutableList()) }
        if (gruppen.isEmpty()) { finish(); return }
        val root = Raster.root(this)
        root.addView(Ui.header(this, "Doppelte Dateien", "Große zuerst · Überschrift antippen = ganze Gruppe", Ui.KOPF))
        info = Ui.text(this, "", 14f, Ui.GOLD, true)
        root.addView(info, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(8) })
        root.addView(Raster.zeile(this,
            Raster.knopf(this, "Kopien markieren", false) { markiert.clear(); gruppen.forEach { g -> markiert.addAll(g.drop(1)) }; aktual() },
            Raster.knopf(this, "Alle markieren", false) { gruppen.forEach { g -> markiert.addAll(g) }; aktual() },
            Raster.knopf(this, "Keine", false) { markiert.clear(); aktual() }))
        root.addView(Raster.zeile(this,
            Raster.knopf(this, "Markierte aussortieren", true) { aussortieren() },
            Raster.knopf(this, "Beim Export weglassen", false) { exportWeglassen() }))
        liste = ListView(this).apply {
            adapter = this@DoppelteDateienActivity.adapter
            divider = null
            setOnItemClickListener { _, _, i, _ ->
                val g = gruppen[zeilen[i].gruppe]
                val f = zeilen[i].datei
                if (f == null) {
                    // Überschrift antippen: ganze Gruppe markieren bzw. abwählen
                    if (g.all { it in markiert }) markiert.removeAll(g.toSet()) else markiert.addAll(g)
                } else if (!markiert.remove(f)) markiert.add(f)
                aktual()
            }
            setOnItemLongClickListener { _, _, i, _ ->
                val f = zeilen[i].datei ?: return@setOnItemLongClickListener true
                val g = gruppen[zeilen[i].gruppe]
                if (g[0] != f) {
                    AlertDialog.Builder(this@DoppelteDateienActivity).setTitle("Als Original festlegen?")
                        .setMessage(ordner(f) + f.name)
                        .setPositiveButton("Ja") { _, _ ->
                            g.remove(f); g.add(0, f)
                            markiert.remove(f)
                            aktual()
                        }.setNegativeButton("Abbrechen", null).show()
                }
                true
            }
        }
        root.addView(liste, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f).apply { topMargin = dp(6) })
        aktual()
    }

    private fun aktual() {
        val z = ArrayList<Zeile>()
        gruppen.forEachIndexed { gi, g ->
            z.add(Zeile(gi, null))
            g.forEach { z.add(Zeile(gi, it)) }
        }
        zeilen = z
        val frei = markiert.sumOf { it.length() }
        val moeglich = gruppen.sumOf { g -> g.drop(1).sumOf { it.length() } }
        info.text = "${gruppen.size} Gruppen · Markiert: ${markiert.size} Dateien (${Dateien.gb(frei)}) von ${Dateien.gb(moeglich)} möglich"
        adapter.notifyDataSetChanged()
    }

    private fun zeileView(z: Zeile): View {
        val g = gruppen[z.gruppe]
        val f = z.datei
        if (f == null) return Ui.text(this, g[0].name + "  ·  " + Dateien.gb(g[0].length()), 15f, 0xFF8FB4FF.toInt(), true).apply {
            setPadding(dp(4), dp(14), dp(4), dp(4))
        }
        val original = g[0] == f
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val rahmen = android.widget.FrameLayout(this)
        val sym = Ui.text(this, symbol(f), 30f, Ui.INK, false).apply { gravity = Gravity.CENTER }
        val bild = android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
        rahmen.addView(sym, android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        rahmen.addView(bild, android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH))
        rahmen.tag = f.path
        cache.get(f.path)?.let { bild.setImageBitmap(it); sym.visibility = View.GONE } ?: Raster.pool.execute {
            val b = vorschau(f)
            if (b != null) {
                cache.put(f.path, b)
                runOnUiThread { if (rahmen.tag == f.path) { bild.setImageBitmap(b); sym.visibility = View.GONE } }
            }
        }
        row.addView(rahmen, LinearLayout.LayoutParams(dp(84), dp(84)).apply { marginEnd = dp(10) })
        val mitte = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mitte.addView(Ui.text(this, "FUNDORT", 10f, Ui.GOLD, true))
        mitte.addView(Ui.text(this, ordner(f), 14f, Ui.INK, true))
        if (f.name != g[0].name) mitte.addView(Ui.text(this, "Name: " + f.name, 12f, Ui.MUTED, false))
        if (original) mitte.addView(Ui.text(this, if (f in markiert) "ORIGINAL – wird aussortiert" else "ORIGINAL – bleibt", 12f, Ui.GOLD, true))
        mitte.addView(Ui.text(this, "${Dateien.gb(f.length())}  ·  ${datum(f.lastModified())}", 12f, Ui.MUTED, false))
        row.addView(mitte, LinearLayout.LayoutParams(0, Ui.WRAP, 1f))
        row.addView(CheckBox(this).apply {
            isChecked = f in markiert
            isClickable = false
            isFocusable = false
        })
        return row
    }

    private fun waehlen(titel: String, text: String, ok: String, aktion: (List<File>) -> Unit) {
        val dateien = markiert.filter { f -> gruppen.any { f in it } }
        if (dateien.isEmpty()) {
            AlertDialog.Builder(this).setMessage("Bitte erst Kopien antippen oder „Alle Kopien markieren“.").setPositiveButton("OK", null).show()
            return
        }
        AlertDialog.Builder(this).setTitle(titel)
            .setMessage("${dateien.size} Dateien (${Dateien.gb(dateien.sumOf { it.length() })}). $text" +
                (gruppen.count { g -> g.all { it in dateien } }.let { if (it > 0) "\n\nAchtung: In $it Gruppen sind ALLE Kopien markiert, dort bleibt keine Datei übrig." else "" }))
            .setPositiveButton(ok) { _, _ -> aktion(dateien) }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun aussortieren() = waehlen("Aussortieren?", "Sie werden in den Ordner „${Aufraeumen.ZIEL}“ verschoben, nicht gelöscht. Das Original bleibt am Platz.", "Verschieben") { dateien ->
        val app = applicationContext
        val gr = gruppen.mapNotNull { g ->
            val weg = g.filter { it in dateien }
            if (weg.isEmpty()) null
            else {
                val bleibt = g.firstOrNull { it !in dateien }
                if (bleibt != null) Aufraeumen.Gruppe(bleibt, weg, emptyList())
                else Aufraeumen.Gruppe(g[0], g.drop(1), emptyList(), true)
            }
        }
        info.text = "Wird verschoben …"
        Thread {
            val text = Aufraeumen.verschieben(app, gr, false, emptySet()) { runOnUiThread { info.text = it } }
            runOnUiThread {
                gruppen.forEach { g -> g.removeAll { !it.exists() } }
                gruppen.removeAll { it.size < 2 }
                markiert.removeAll { !it.exists() }
                aktual()
                AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK") { _, _ -> if (gruppen.isEmpty()) finish() }.show()
            }
        }.start()
    }

    private fun exportWeglassen() = waehlen("Beim Export weglassen?", "Sie kommen beim nächsten Export nicht in die ZIP. Auf dem Handy bleibt alles, wie es ist.", "Merken") { dateien ->
        Auswahl.ausgeschlossen.addAll(dateien.map { "Dateien/" + it.relativeTo(Dateien.basis()).path })
        AlertDialog.Builder(this).setMessage("${dateien.size} Dateien werden beim nächsten Export weggelassen.").setPositiveButton("OK", null).show()
    }
}
