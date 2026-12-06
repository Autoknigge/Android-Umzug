package de.autoknigge.androidumzug

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

/** Durchgehend scrollbares Raster mit Vorschaubildern, die erst beim Hinscrollen geladen werden. */
class Raster(
    private val a: Activity,
    private val items: List<File>,
    private val markiert: (File) -> Boolean,
    private val farbe: Int,
    private val kopf: (File) -> String,
    private val unten: (File) -> String?,
    private val klick: (File) -> Unit,
    private val lang: ((File) -> Unit)?
) {
    companion object {
        private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 10).toInt()) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
        }
        val pool = Executors.newFixedThreadPool(3) { r -> Thread(r).apply { isDaemon = true } }

        fun vorschau(f: File): Bitmap? = try {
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

        /** Bildschirm aus fester Leiste oben und Inhalt darunter. */
        fun root(a: Activity): LinearLayout {
            fun dp(v: Int) = Ui.dp(a, v)
            val root = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.gradient()
                setPadding(dp(12), dp(8), dp(12), dp(8))
                @Suppress("DEPRECATION")
                setOnApplyWindowInsetsListener { v, i ->
                    v.setPadding(i.systemWindowInsetLeft + dp(12), i.systemWindowInsetTop + dp(8),
                        i.systemWindowInsetRight + dp(12), i.systemWindowInsetBottom + dp(8))
                    i
                }
            }
            a.setContentView(root)
            return root
        }

        fun knopf(a: Activity, label: String, primary: Boolean, onClick: () -> Unit): Button =
            Ui.button(a, label, primary, onClick).apply { textSize = 13f }

        /** Zeile mit gleich breiten Knöpfen. */
        fun zeile(a: Activity, vararg b: View): LinearLayout = LinearLayout(a).apply {
            for (v in b) addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(a, 4) })
        }
    }

    private class Zelle(a: Activity) : LinearLayout(a) {
        val bild = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val name: TextView = Ui.text(a, "", 11f, Ui.INK, false).apply { maxLines = 2 }
        val extra: TextView = Ui.text(a, "", 10f, Ui.GOLD, false).apply { maxLines = 3 }

        init {
            orientation = VERTICAL
            val p = Ui.dp(a, 3)
            setPadding(p, p, p, p)
            addView(bild, LayoutParams(Ui.MATCH, Ui.dp(a, 100)))
            addView(name)
            addView(extra)
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? Zelle) ?: Zelle(a)
            val f = items[position]
            cell.setBackgroundColor(if (markiert(f)) farbe else Color.TRANSPARENT)
            cell.name.text = kopf(f)
            val extra = unten(f)
            cell.extra.text = extra.orEmpty()
            cell.extra.visibility = if (extra == null) View.GONE else View.VISIBLE
            cell.bild.tag = f.path
            val b = cache.get(f.path)
            if (b != null) cell.bild.setImageBitmap(b)
            else {
                cell.bild.setImageDrawable(null)
                pool.execute {
                    if (cell.bild.tag != f.path) return@execute // inzwischen weitergescrollt
                    val bm = vorschau(f) ?: return@execute
                    cache.put(f.path, bm)
                    a.runOnUiThread { if (cell.bild.tag == f.path) cell.bild.setImageBitmap(bm) }
                }
            }
            return cell
        }
    }

    val view = GridView(a).apply {
        numColumns = 3
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        horizontalSpacing = Ui.dp(a, 4)
        verticalSpacing = Ui.dp(a, 4)
        adapter = this@Raster.adapter
        setOnItemClickListener { _, _, pos, _ ->
            klick(items[pos])
            refresh()
        }
        lang?.let { l -> setOnItemLongClickListener { _, _, pos, _ -> l(items[pos]); true } }
    }

    fun refresh() = adapter.notifyDataSetChanged()
}
