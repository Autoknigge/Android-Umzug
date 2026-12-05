package de.autoknigge.androidumzug

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** Von Hand eingetragene Angaben und Screenshots (nur Pro). Android lässt diese Dinge nicht auslesen. */
object Notizen {
    val fields = listOf(
        "start" to "Startbildschirm: Seiten, Ordner und Apps darin",
        "mail" to "E-Mail-Konten: Adresse, Server, Ports (keine Passwörter)",
        "wlan" to "WLAN und Bluetooth-Geräte (keine Passwörter)",
        "anzeige" to "Anzeige, Töne, Hintergrundbild, sonstige Einstellungen",
        "wecker" to "Wecker: Uhrzeiten, Tage, Töne",
        "benachrichtigung" to "Benachrichtigungen: was bei welcher App an oder aus ist",
        "apps" to "Apps: was neu einzurichten ist",
        "sonst" to "Sonstiges"
    )

    fun shots(c: Context) = File(c.filesDir, "screenshots").apply { mkdirs() }

    fun export(c: Context, zip: Zip, report: Report) {
        val prefs = c.getSharedPreferences("notizen", Context.MODE_PRIVATE)
        zip.text("Notizen/notizen.txt", fields.joinToString("\r\n\r\n") { (k, t) -> "== $t ==\r\n" + prefs.getString(k, "").orEmpty() })
        val files = shots(c).listFiles().orEmpty()
        files.forEach { f -> f.inputStream().use { zip.add("Notizen/Screenshots/${f.name}", it) } }
        report.add("Notizfelder ausgefüllt: ${fields.count { !prefs.getString(it.first, "").isNullOrBlank() }}, Screenshots: ${files.size}")
    }
}

class NotesActivity : Activity() {
    private val inputs = HashMap<String, EditText>()
    private lateinit var count: TextView

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun prefs() = getSharedPreferences("notizen", MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(24))
        }
        fun add(v: android.view.View, top: Int = 8) =
            box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })

        add(Ui.header(this, "Eigene Notizen", "Was Android nicht auslesen lässt", Ui.TILE_MOSS), 0)
        for ((key, title) in Notizen.fields) {
            add(Ui.text(this, title, 14f, Ui.INK, true), 14)
            val e = EditText(this).apply {
                setText(prefs().getString(key, ""))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minLines = 3
                gravity = Gravity.TOP
                setTextColor(Color.WHITE)
                background = Ui.round(this@NotesActivity, Ui.SURFACE, 10)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            inputs[key] = e
            add(e, 4)
        }
        count = Ui.text(this, "", 14f, Ui.INK, false)
        add(count, 14)
        add(Ui.button(this, "Screenshots hinzufügen", false) {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 1)
        })
        add(Ui.button(this, "Screenshots entfernen", false) {
            Notizen.shots(this).listFiles()?.forEach { it.delete() }
            showCount()
        })
        add(Ui.button(this, "Speichern und zurück", true) { finish() })
        showCount()
        window.decorView.setBackgroundColor(Ui.BG_TOP)
        setContentView(ScrollView(this).apply {
            background = Ui.gradient()
            addView(box)
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        })
    }

    private fun showCount() {
        count.text = "Angehängte Screenshots: ${Notizen.shots(this).listFiles()?.size ?: 0}"
    }

    override fun onPause() {
        super.onPause()
        val editor = prefs().edit()
        inputs.forEach { (k, e) -> editor.putString(k, e.text.toString()) }
        editor.apply()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK || data == null) return
        val uris = data.clipData?.let { c -> (0 until c.itemCount).map { c.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        var failed = 0
        uris.forEachIndexed { i, uri ->
            try {
                val ext = if (contentResolver.getType(uri) == "image/png") "png" else "jpg"
                val target = File(Notizen.shots(this), "bild_${System.currentTimeMillis()}_$i.$ext")
                contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
            } catch (e: Exception) {
                failed++
            }
        }
        if (failed > 0) Toast.makeText(this, "$failed Bilder nicht lesbar", Toast.LENGTH_LONG).show()
        showCount()
    }
}
