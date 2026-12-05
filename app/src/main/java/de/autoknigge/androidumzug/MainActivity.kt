package de.autoknigge.androidumzug

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private class Item(
        val key: String, val title: String, val sub: String, val colors: Ui.TileColors,
        val permissions: List<String> = emptyList(), val files: Boolean = false, var on: Boolean = true
    )

    private val pro by lazy { resources.getBoolean(R.bool.pro) }

    private val items by lazy { listOfNotNull(
        Item("whatsapp", "💬 WhatsApp + Business", "Medien und Chat-Backups", Ui.TILE_PINE, files = true),
        Item("kontakte", "👤 Kontakte", "Alle Nummern mit Bezeichnungen", Ui.TILE_YELLOW, listOf(Manifest.permission.READ_CONTACTS)),
        Item("dateien", "📁 Fotos & Dateien", "Alles Übrige im Gerätespeicher", Ui.TILE_AMBER, files = true),
        Item("kalender", "📅 Kalender", "Termine", Ui.TILE_TEAL, listOf(Manifest.permission.READ_CALENDAR)),
        if (!pro) null else Item("anrufe", "📞 Anrufliste", "Verlauf der Anrufe", Ui.TILE_BROWN, listOf(Manifest.permission.READ_CALL_LOG), on = false),
        Item("toene", "🔔 Klingeltöne", "Anruf, Benachrichtigung, Wecksignal", Ui.TILE_AMBER),
        Item("hintergrund", "🖼️ Hintergrundbild", "Nur wenn Android es erlaubt", Ui.TILE_PINE),
        Item("einstellungen", "⚙️ Einstellungsliste", "Helligkeit, Lautstärken zum Nachschlagen", Ui.TILE_TEAL),
        Item("bluetooth", "🔵 Bluetooth-Geräte", "Namensliste zum Neukoppeln", Ui.TILE_YELLOW,
            if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()),
        Item("apps", "📱 App-Liste", "Nur Namen, keine App-Daten", Ui.TILE_OLIVE),
        if (!pro) null else Item("notizen", "📝 Notizen & Screenshots", "Startbildschirm, Ordner, Einstellungen", Ui.TILE_MOSS)
    ) }

    private var password: CharArray? = null
    private var busy = false
    private val ordner = LinkedHashSet<Uri>()
    private lateinit var status: TextView

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(16))
        }
        fun add(v: android.view.View, top: Int = 6) =
            box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })

        add(Ui.header(this, getString(R.string.app_name), "Deine Daten in einer ZIP-Datei", Ui.TILE_MOSS), 0)
        val guide = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.tile3d(this@MainActivity, Ui.TILE_MOSS.fill)
            setPadding(dp(18), dp(10), dp(20), dp(16))
            addView(Ui.text(this@MainActivity, "🧭 So ziehst du um", 17f, Ui.TILE_MOSS.title, true))
            addView(Ui.text(this@MainActivity, "Anleitung für das neue Handy", 13f, Ui.TILE_MOSS.text, false))
        }
        Ui.pressEffect(this, guide)
        guide.setOnClickListener { startActivity(Intent(this, GuideActivity::class.java)) }
        add(guide)
        for (item in items) add(tile(item))
        if (pro) add(Ui.button(this, "Notizen eintragen", false) {
            startActivity(Intent(this, NotesActivity::class.java))
        }, 10)
        status = Ui.text(this, "Antippen zum An- oder Abwählen.", 14f, Ui.INK, false)
        add(status, 10)
        add(Ui.button(this, "SD-Karte / Ordner hinzufügen", false) {
            if (!busy) {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 4)
            }
        }, 8)
        add(Ui.button(this, "ZIP exportieren", true) { startExport() }, 8)
        add(Ui.button(this, "Kontakte abgleichen", false) { pickRestore() })
        add(Ui.button(this, "Kalender wiederherstellen", false) { pickCalendar() })
        add(Ui.button(this, "Töne & Hintergrund übernehmen", false) { pickDevice() })
        add(Ui.text(this, "Nicht möglich: E-Mail-Einstellungen, Passwörter, Startbildschirm, interne App-Daten.", 12f, Ui.MUTED, false), 10)
        fun link(label: String, url: String) = Ui.text(this, label, 13f, Ui.GOLD, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) {}
            }
        }
        val foot = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(link("Datenschutz", "https://autoknigge.de/androidumzug/datenschutz.html"))
            addView(link("Impressum", "https://autoknigge.de/impressum"))
        }
        add(foot, 10)
        add(link("Eine Idee von autoknigge.de", "https://autoknigge.de"), 0)

        val scroll = ScrollView(this).apply {
            background = Ui.gradient()
            addView(box)
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        window.decorView.setBackgroundColor(Ui.BG_TOP)
        setContentView(scroll)
    }

    private fun tile(item: Item): LinearLayout {
        val title = Ui.text(this, "", 17f, item.colors.title, true)
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.tile3d(this@MainActivity, item.colors.fill)
            setPadding(dp(18), dp(10), dp(20), dp(16))
            addView(title)
            addView(Ui.text(this@MainActivity, item.sub, 13f, item.colors.text, false))
        }
        fun show() {
            title.text = (if (item.on) "☑ " else "☐ ") + item.title
            tile.alpha = if (item.on) 1f else 0.55f
        }
        show()
        Ui.pressEffect(this, tile)
        tile.setOnClickListener { if (!busy) { item.on = !item.on; show() } }
        return tile
    }

    private fun message(title: String, text: String) {
        if (!isFinishing && !isDestroyed) AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show()
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun hasFileAccess() =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else granted(Manifest.permission.READ_EXTERNAL_STORAGE)

    private fun startExport() {
        if (busy) return
        val chosen = items.filter { it.on }
        if (chosen.isEmpty() && ordner.isEmpty()) return message("Nichts gewählt", "Bitte mindestens eine Kachel antippen.")
        val needFiles = chosen.any { it.files }
        if (needFiles && Build.VERSION.SDK_INT >= 30 && !hasFileAccess()) {
            AlertDialog.Builder(this).setTitle("Zugriff auf alle Dateien")
                .setMessage("Bitte im nächsten Bildschirm für Android Umzug erlauben. Danach zurückkehren und erneut auf Exportieren tippen.")
                .setPositiveButton("Weiter") { _, _ ->
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Abbrechen", null).show()
            return
        }
        val wanted = chosen.flatMap { it.permissions }.toMutableList()
        if (needFiles && Build.VERSION.SDK_INT < 30) wanted.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        val missing = wanted.filter { !granted(it) }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1) else askPassword()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (requestCode == 5) {
            if (granted(Manifest.permission.READ_CALENDAR) && granted(Manifest.permission.WRITE_CALENDAR)) open(5)
            else message("Keine Berechtigung", "Ohne Kalender-Zugriff ist keine Wiederherstellung möglich.")
            return
        }
        if (requestCode == 2) {
            if (granted(Manifest.permission.WRITE_CONTACTS)) openZip()
            else message("Keine Berechtigung", "Ohne Kontakt-Zugriff ist keine Wiederherstellung möglich.")
            return
        }
        val denied = items.filter { i -> i.on && (i.permissions.any { !granted(it) } || (i.files && !hasFileAccess())) }
        if (denied.isEmpty()) askPassword()
        else message(
            "Berechtigung fehlt",
            denied.joinToString("\n") { it.title } +
                "\n\nErlaube sie in den App-Einstellungen oder wähle die Kachel ab. Bei gesperrten Berechtigungen ggf. in der App-Info über das Menü „Eingeschränkte Einstellungen zulassen“ wählen."
        )
    }

    private fun passwordField() = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        hint = "Passwort"
    }

    private fun askPassword() {
        val field = passwordField()
        AlertDialog.Builder(this).setTitle("ZIP-Passwort (empfohlen)")
            .setMessage("Leer lassen = ohne Schutz. Ein vergessenes Passwort lässt sich nicht wiederherstellen. Zum Öffnen am PC z. B. 7-Zip verwenden.")
            .setView(field)
            .setPositiveButton("Speicherort wählen") { _, _ ->
                password = field.text.toString().takeIf { it.isNotEmpty() }?.toCharArray()
                val name = "AndroidUmzug_" + SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.GERMANY).format(Date()) + ".zip"
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip").putExtra(Intent.EXTRA_TITLE, name), 1)
            }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun pickRestore() {
        if (busy) return
        if (!granted(Manifest.permission.WRITE_CONTACTS)) requestPermissions(arrayOf(Manifest.permission.WRITE_CONTACTS), 2)
        else openZip()
    }

    private fun pickDevice() {
        if (busy) return
        if (!Settings.System.canWrite(this)) {
            AlertDialog.Builder(this).setTitle("Töne automatisch setzen?")
                .setMessage("Dafür braucht die App „Systemeinstellungen ändern“. Ohne diese Erlaubnis werden die Töne nur gespeichert.")
                .setPositiveButton("Erlauben") { _, _ ->
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Ohne weiter") { _, _ -> open(3) }.show()
        } else open(3)
    }

    private fun open(request: Int) {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), request)
    }

    private fun askZipPassword(title: String, info: String, then: (CharArray?) -> Unit) {
        val field = passwordField()
        AlertDialog.Builder(this).setTitle(title).setMessage("$info\n\nPasswort der ZIP (sonst leer):").setView(field)
            .setPositiveButton("Weiter") { _, _ -> then(field.text.toString().takeIf { it.isNotEmpty() }?.toCharArray()) }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun pickCalendar() {
        if (busy) return
        val need = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        if (need.all { granted(it) }) open(5) else requestPermissions(need, 5)
    }

    private fun openZip() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 2)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null || busy) return
        if (requestCode == 1) export(uri)
        if (requestCode == 4) {
            ordner.add(uri)
            status.text = "Zusätzliche Ordner im nächsten Export: ${ordner.size}"
        }
        if (requestCode == 5) askZipPassword("Kalender wiederherstellen", "Fehlende Termine kommen in einen neuen lokalen Kalender. Vorhandenes bleibt.") { pw ->
            val app = applicationContext
            work("Termine werden eingetragen …") {
                contentResolver.openInputStream(uri)!!.use { Zusatz.kalenderZurueck(app, it, pw) }
            }
        }
        if (requestCode == 2) askZipPassword("Kontakte abgleichen", "Zuerst wird nur verglichen.") { pw ->
            val app = applicationContext
            var plan: Plan? = null
            work("Kontakte werden verglichen …", {
                plan?.let {
                    RestoreActivity.plan = it
                    RestoreActivity.zip = uri
                    RestoreActivity.password = pw
                    startActivity(Intent(this, RestoreActivity::class.java))
                }
            }) {
                plan = contentResolver.openInputStream(uri)!!.use { Abgleich.lesen(app, it, pw) }
                ""
            }
        }
        if (requestCode == 3) askZipPassword("Töne & Hintergrund", "Ersetzt die jetzigen Töne und Hintergrundbilder, soweit in der ZIP vorhanden.") { pw ->
            val app = applicationContext
            work("Wird übernommen …") { Geraet.uebernehmen(app, { contentResolver.openInputStream(uri)!! }, pw) }
        }
    }

    private fun progress(text: String) = runOnUiThread { status.text = text }

    private fun work(start: String, after: () -> Unit = {}, job: () -> String) {
        busy = true
        status.text = start
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Thread {
            val result = try {
                job()
            } catch (e: Throwable) {
                "Abgebrochen: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread {
                busy = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                status.text = "Fertig."
                if (result.isEmpty()) after() else message("Ergebnis", result)
            }
        }.start()
    }

    private fun export(uri: Uri) {
        val chosen = items.filter { it.on }.map { it.key }.toSet()
        val pw = password
        val app = applicationContext
        work("Export läuft. App bitte geöffnet lassen.") {
            val report = Report()
            try {
                Zip(contentResolver.openOutputStream(uri, "w")!!, pw).use { zip ->
                    fun part(key: String, title: String, job: () -> Unit) {
                        if (key !in chosen) return
                        progress("Exportiere $title … App geöffnet lassen.")
                        try { job() } catch (e: java.io.IOException) { throw e } catch (e: Exception) { report.error("$title: ${e.message}") }
                    }
                    part("kontakte", "Kontakte") { Daten.contacts(app, zip, report) }
                    part("kalender", "Kalender") { Daten.calendar(app, zip, report) }
                    part("anrufe", "Anrufliste") { Daten.calls(app, zip, report) }
                    part("toene", "Klingeltöne") { Geraet.toene(app, zip, report) }
                    part("hintergrund", "Hintergrundbild") { Geraet.hintergrund(app, zip, report) }
                    part("einstellungen", "Einstellungen") { Geraet.einstellungen(app, zip, report) }
                    part("bluetooth", "Bluetooth") { Zusatz.bluetooth(app, zip, report) }
                    part("apps", "App-Liste") { Daten.apps(app, zip, report) }

                    part("notizen", "Notizen") { Notizen.export(app, zip, report) }

                    @Suppress("DEPRECATION")
                    val base = Environment.getExternalStorageDirectory()
                    val whatsapp = listOf("Android/media/com.whatsapp", "Android/media/com.whatsapp.w4b", "WhatsApp", "WhatsApp Business")
                        .map { File(base, it) }
                    val count = LongArray(2)
                    val tick: (Int) -> Unit = { progress("$it Dateien gepackt … App geöffnet lassen.") }
                    part("whatsapp", "WhatsApp") {
                        val found = whatsapp.filter { it.isDirectory }
                        if (found.isEmpty()) report.error("Kein WhatsApp-Ordner gefunden")
                        found.forEach {
                            report.add("Ordner: ${it.relativeTo(base).path}")
                            Daten.folder(it, base, zip, report, emptySet(), tick, count)
                        }
                    }
                    part("dateien", "Dateien") {
                        // "Android" enthält gesperrte App-Daten; die WhatsApp-Ordner haben eine eigene Kachel.
                        val skip = (whatsapp + File(base, "Android")).toSet()
                        Daten.folder(base, base, zip, report, skip, tick, count)
                        report.add("Hinweis: Ordner Android (außer WhatsApp) ist nicht enthalten; SD-Karte nur, wenn hinzugefügt.")
                    }
                    ordner.toList().forEachIndexed { i, tree ->
                        progress("Exportiere zusätzlichen Ordner ${i + 1} … App geöffnet lassen.")
                        try {
                            Zusatz.baum(app, tree, zip, "Weitere_Ordner/${i + 1}", report, count, tick)
                        } catch (e: java.io.IOException) {
                            throw e
                        } catch (e: Exception) {
                            report.error("Zusätzlicher Ordner ${i + 1}: ${e.message}")
                        }
                    }
                    if ("whatsapp" in chosen || "dateien" in chosen || ordner.isNotEmpty()) report.add("Dateien: ${count[0]} (${count[1] / 1_000_000} MB)")
                    zip.text("Anleitung.txt", "\uFEFF" + Anleitung.text())
                    zip.text("Pruefbericht.txt", report.toString())
                }
            } catch (e: Throwable) {
                // Unvollständige ZIP nicht liegen lassen
                try { DocumentsContract.deleteDocument(contentResolver, uri) } catch (x: Exception) {}
                throw e
            }
            report.toString().lines().take(30).joinToString("\n") + "\n\nVollständig in Pruefbericht.txt (in der ZIP)."
        }
    }
}
