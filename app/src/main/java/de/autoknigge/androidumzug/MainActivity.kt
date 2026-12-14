package de.autoknigge.androidumzug

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private class Item(
        val key: String, val title: String, val sub: String,
        val permissions: List<String> = emptyList(), val files: Boolean = false, var on: Boolean = true
    )

    private val pro by lazy { resources.getBoolean(R.bool.pro) }

    private val items by lazy { listOfNotNull(
        Item("whatsapp", "💬 WhatsApp + Business", "Medien und Chat-Backups", files = true),
        Item("kontakte", "👤 Kontakte", "Alle Nummern mit Bezeichnungen", listOf(Manifest.permission.READ_CONTACTS)),
        Item("dateien", "📁 Fotos & Dateien", "Alles Übrige im Gerätespeicher", files = true),
        Item("kalender", "📅 Kalender", "Termine", listOf(Manifest.permission.READ_CALENDAR)),
        Item("anrufe", "📞 Anrufliste", "Verlauf der Anrufe, mit eigenem Passwort", listOf(Manifest.permission.READ_CALL_LOG), on = true),
        Item("toene", "🔔 Klingeltöne", "Anruf, Benachrichtigung, Wecksignal"),
        Item("hintergrund", "🖼️ Hintergrundbild", "Nur wenn Android es erlaubt"),
        Item("einstellungen", "⚙️ Einstellungsliste", "Helligkeit, Lautstärken zum Nachschlagen"),
        Item("bluetooth", "🔵 Bluetooth-Geräte", "Namensliste zum Neukoppeln",
            if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()),
        Item("apps", "📱 App-Liste", "Namen mit Download-Link, keine App-Daten"),
        if (!pro) null else Item("notizen", "📝 Notizen & Screenshots", "Startbildschirm, Ordner, Einstellungen")
    ) }

    private var password: CharArray? = null
    private var sand: android.widget.TextView? = null
    private var sandAnim: android.animation.ObjectAnimator? = null
    private var busy = false
        set(v) {
            field = v
            val t = sand ?: return
            if (v) {
                t.visibility = android.view.View.VISIBLE
                if (sandAnim == null) sandAnim = android.animation.ObjectAnimator.ofFloat(t, "rotation", 0f, 360f).apply {
                    duration = 1600; repeatCount = android.animation.ValueAnimator.INFINITE
                    interpolator = android.view.animation.LinearInterpolator()
                }
                if (sandAnim?.isRunning != true) sandAnim?.start()
            } else {
                sandAnim?.cancel(); t.rotation = 0f; t.visibility = android.view.View.GONE
            }
        }
    private var mehrere = false
    private var nurNeu = false
    private var farbIndex = 0
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            if (::stopBtn.isInitialized) stopBtn.alpha = if (ExportService.running) 1f else 0.4f
            if (::nativeBox.isInitialized) { if (ExportService.running) Ads.loadNative(this@MainActivity, nativeBox) else Ads.hideNative(nativeBox) }
            if (ExportService.running) {
                status.text = ExportService.status
                handler.postDelayed(this, 500)
            } else ExportService.result?.let {
                ExportService.result = null
                busy = false
                status.text = "Fertig."
                message("Ergebnis", it)
            }
        }
    }

    private fun farbe() = Ui.farbe(Ui.FARBEN[farbIndex++ % Ui.FARBEN.size])

    override fun onResume() {
        super.onResume()
        if (ExportService.running) busy = true
        handler.post(poll)
    }

    override fun onDestroy() {
        super.onDestroy()
        Ads.destroy()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(poll)
    }
    private lateinit var status: TextView
    private lateinit var stopBtn: android.widget.Button
    private lateinit var nativeBox: LinearLayout

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(16))
        }
        fun add(v: android.view.View, top: Int = 6) =
            box.addView(v, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP).apply { topMargin = dp(top) })

        val kopf = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.kopf)
            adjustViewBounds = true
            contentDescription = getString(R.string.app_name)
        }
        val version = try { packageManager.getPackageInfo(packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() } } catch (e: Exception) { null }
        val vTxt = android.widget.TextView(this).apply {
            text = "$version"
            textSize = 12f
            setTextColor(Ui.GOLD)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK)
            visibility = if (version == null) android.view.View.GONE else android.view.View.VISIBLE
        }
        val kopfRahmen = android.widget.FrameLayout(this)
        kopfRahmen.addView(kopf, android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        kopfRahmen.addView(vTxt, android.widget.FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.BOTTOM or Gravity.START))
        // Unter die beiden Handys in das freie Dreieck (links unten): Position relativ zur Bildgröße
        kopf.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val w = r - l; val h = b - t
            val lp = vTxt.layoutParams as android.widget.FrameLayout.LayoutParams
            val links = (w * 0.09f).toInt(); val unten = (h * 0.20f).toInt()
            if (lp.leftMargin != links || lp.bottomMargin != unten) {
                lp.leftMargin = links; lp.bottomMargin = unten; lp.width = (w * 0.26f).toInt()
                vTxt.layoutParams = lp
            }
        }
        add(kopfRahmen, 0)
        farbIndex = 0
        add(link("🧭 So ziehst du um", "Anleitung für das neue Handy", GuideActivity::class.java))
        add(link("✅ Checkliste", "Banking, ELSTER, 2FA und mehr", ChecklistActivity::class.java))
        for (item in items) add(tile(item, farbe()))
        if (pro) add(Ui.button(this, "Notizen eintragen", false) {
            startActivity(Intent(this, NotesActivity::class.java))
        }, 10)
        fun section(t: String) = add(Ui.text(this, t, 17f, Ui.GOLD, true), 18)
        fun button(t: String, primary: Boolean = false, action: () -> Unit) = add(Ui.button(this, t, primary) { if (!busy) action() })
        fun option(t: String, change: (Boolean) -> Unit) = add(android.widget.CheckBox(this).apply {
            text = t
            setTextColor(Ui.INK)
            setOnCheckedChangeListener { _, v -> change(v) }
        })
        section("Duplikate aufräumen (auch ohne Umzug möglich)")
        button("🧹 Duplikate auswählen") {
            if (fileAccess()) {
                if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
                } else startActivity(Intent(this, AufraeumActivity::class.java))
            }
        }
        button("🗂 Aussortiertes ansehen und zurücklegen") {
            if (fileAccess()) startActivity(Intent(this, AussortiertActivity::class.java))
        }
        section("Vorbereiten")
        button("SD-Karte / Ordner hinzufügen") {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 4)
        }
        button("Größe & Speicher prüfen") { sizes() }
        button("Große Dateien abwählen") { bigFiles() }
        section("Exportieren (altes Handy)")
        option("Mehrere ZIPs in einen Ordner (je max. ca. 3,8 GB)") { mehrere = it }
        option("Nur neue Dateien seit dem letzten Export") { nurNeu = it }
        status = Ui.text(this, "Kacheln antippen zum An- oder Abwählen.", 14f, Ui.INK, false)
        add(status, 8)
        val zeile = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val exportBtn = Ui.button(this, "ZIP exportieren", true) { if (!busy) startExport() }
        sand = android.widget.TextView(this).apply {
            text = "⏳"; textSize = 22f; visibility = android.view.View.GONE
            isClickable = false
        }
        val frame = android.widget.FrameLayout(this)
        frame.addView(exportBtn, android.widget.FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        frame.addView(sand, android.widget.FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(16); bottomMargin = dp(4) })
        zeile.addView(frame, LinearLayout.LayoutParams(0, Ui.WRAP, 3f))
        busy = busy
        stopBtn = Ui.stopButton(this, "■ Stopp") {
            if (ExportService.running) AlertDialog.Builder(this).setTitle("Export stoppen?")
                .setMessage("Die unvollständige ZIP wird gelöscht. Du kannst danach neu starten.")
                .setPositiveButton("Stoppen") { _, _ -> ExportService.abbruch = true; status.text = "Wird gestoppt …" }
                .setNegativeButton("Weiter exportieren", null).show()
        }.apply { alpha = 0.4f }
        zeile.addView(stopBtn, LinearLayout.LayoutParams(0, Ui.WRAP, 1f).apply { leftMargin = dp(10) })
        add(zeile)
        nativeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = android.view.View.GONE }
        add(nativeBox, 28) // bewusst mit Abstand zum Stopp-Knopf
        section("Neues Handy")
        button("Kontakte abgleichen") { pickRestore() }
        button("Kalender wiederherstellen") { pickCalendar() }
        button("Anrufliste wiederherstellen") { pickCalls() }
        button("Fotos & Dateien wiederherstellen") { pickFiles() }
        button("Töne & Hintergrund übernehmen") { pickDevice() }
        button("Vergleich: Was ist angekommen?") { pickCompare() }
        add(Ui.text(this, "Nicht möglich: E-Mail-Einstellungen, Passwörter, Startbildschirm, interne App-Daten.", 12f, Ui.MUTED, false), 10)
        fun web(label: String, url: String) = Ui.text(this, label, 13f, Ui.GOLD, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) {}
            }
        }
        fun fuss(t: android.widget.TextView) = t.apply {
            textSize = 12f; isSingleLine = true; setPadding(dp(6), dp(10), dp(6), dp(10))
        }
        val foot = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(fuss(web("Datenschutz", "https://autoknigge.de/androidumzug/datenschutz.html")))
            addView(fuss(web("Impressum", "https://autoknigge.de/impressum")))
            addView(fuss(web("Werbe-Einstellungen", "")).apply { setOnClickListener { Ads.privacyOptions(this@MainActivity) } })
        }
        add(foot, 10)
        add(web("Eine Idee von autoknigge.de", "https://autoknigge.de"), 0)

        val scroll = ScrollView(this).apply {
            background = Ui.gradient()
            addView(box)
        }
        // Banner bleibt unten sichtbar; die Fensterränder gelten für das Ganze.
        val adBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG_BOTTOM)
            addView(scroll, LinearLayout.LayoutParams(Ui.MATCH, 0, 1f))
            addView(adBox, LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        window.decorView.setBackgroundColor(Ui.BG_TOP)
        setContentView(root)
        Ads.attach(this, adBox)
    }

    private fun kachel(colors: Ui.TileColors, title: TextView, sub: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = Ui.tile3d(this@MainActivity, colors.fill)
        setPadding(dp(16), dp(11), dp(20), dp(19))
        title.gravity = Gravity.CENTER
        addView(title)
        addView(Ui.text(this@MainActivity, sub, 13f, colors.text, false).apply { gravity = Gravity.CENTER })
        Ui.pressEffect(this@MainActivity, this)
    }

    private fun link(label: String, sub: String, target: Class<*>): LinearLayout {
        val c = farbe()
        return kachel(c, Ui.text(this, label, 17f, c.title, true), sub).apply {
            setOnClickListener { startActivity(Intent(this@MainActivity, target)) }
        }
    }

    private fun tile(item: Item, colors: Ui.TileColors): LinearLayout {
        val title = Ui.text(this, "", 17f, colors.title, true)
        val tile = kachel(colors, title, item.sub)
        fun show() {
            title.text = (if (item.on) "☑ " else "☐ ") + item.title
            tile.alpha = if (item.on) 1f else 0.55f
        }
        show()
        tile.setOnClickListener {
            if (busy) return@setOnClickListener
            item.on = !item.on; show()
        }
        return tile
    }

    /** Vor dem Sichern: für WhatsApp und Fotos & Dateien die Ordner abfragen (Voreinstellung: alles). */
    private fun ordnerAbfragen(weiter: () -> Unit) {
        fun dat() {
            val it = items.firstOrNull { i -> i.key == "dateien" && i.on }
            if (it != null) ordnerWaehlen(it, Baeume.export, false) { weiter() } else weiter()
        }
        val wa = items.firstOrNull { i -> i.key == "whatsapp" && i.on }
        if (wa != null) ordnerWaehlen(wa, Baeume.whatsapp, true) { dat() } else dat()
    }

    /** Kachel „Fotos & Dateien“: Ordner (mit Unterordnern) zum Sichern auswählen. */
    private fun ordnerWaehlen(item: Item, b: Baum, wa: Boolean, done: () -> Unit) {
        if (!fileAccess()) return
        val app = applicationContext
        work("Ordner werden gelesen …", {
            b.abschluss = { item.on = !b.nichts && b.irgendeinAn(); done() }
            Baeume.aktiv = b
            startActivity(Intent(this, OrdnerAuswahlActivity::class.java))
        }) {
            val liste = Dateien.sammeln(app, wa, !wa, null)
                .filter { it.gruppe == (if (wa) "whatsapp" else "dateien") }.map { it.name.removePrefix("Dateien/") to it.size }
            b.aus.clear()
            b.bauen(liste)
            ""
        }
    }

    /** Fragt bei Bedarf den Dateizugriff an; true = vorhanden. */
    private fun fileAccess(): Boolean {
        if (hasFileAccess()) return true
        if (Build.VERSION.SDK_INT >= 30) {
            AlertDialog.Builder(this).setTitle("Zugriff auf alle Dateien")
                .setMessage("Bitte im nächsten Bildschirm erlauben. Danach zurückkehren und den Knopf erneut antippen.")
                .setPositiveButton("Weiter") { _, _ ->
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                }
                .setNegativeButton("Abbrechen", null).show()
        } else requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 9)
        return false
    }

    private fun on(key: String) = items.any { it.key == key && it.on }

    private fun sizes() {
        if (!fileAccess()) return
        val chosen = items.filter { it.on }.map { it.key }.toSet()
        val app = applicationContext
        work("Größen werden berechnet …") {
            Dateien.speicherBericht(app, Dateien.sammeln(app, "whatsapp" in chosen, "dateien" in chosen, null), chosen)
        }
    }

    private fun duplicates() {
        if (!fileAccess()) return
        val app = applicationContext
        val dateien = on("dateien")
        var found = 0
        work("Suche Duplikate …", {
            if (found == 0) message("Duplikate", "Keine identischen Fotos oder Videos gefunden.")
            else startActivity(Intent(this, AuswahlActivity::class.java))
        }) {
            val groups = Dateien.duplikate(Dateien.sammeln(app, false, dateien, null)) { progress("$it Dateien verglichen …") }
            // Vorauswahl: je Gruppe eine Datei
            Auswahl.duplikate.flatten().forEach { Auswahl.ausgeschlossen.remove(it.name) }
            for (g in groups) {
                val keep = Dateien.bevorzugt(g)
                g.filter { it !== keep }.forEach { Auswahl.ausgeschlossen.add(it.name) }
            }
            Auswahl.duplikate = groups
            found = groups.size
            ""
        }
    }

    private fun bigFiles() {
        if (!fileAccess()) return
        val app = applicationContext
        val wa = on("whatsapp")
        val dateien = on("dateien")
        work("Suche große Dateien …", {
            startActivity(Intent(this, AuswahlActivity::class.java).putExtra("gross", true))
        }) {
            Auswahl.gross = Dateien.sammeln(app, wa, dateien, null).sortedByDescending { it.size }.take(60)
            ""
        }
    }

    private fun pickCompare() {
        if (!fileAccess()) return
        val need = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR)
        if (!need.all { granted(it) }) return requestPermissions(need, 6)
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 6)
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
        if (chosen.isEmpty() && Auswahl.ordner.isEmpty()) return message("Nichts gewählt", "Bitte mindestens eine Kachel antippen.")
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
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1) else ordnerAbfragen { askPassword() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        if (requestCode == 9) return
        if (requestCode == 10) {
            // Auch ohne Benachrichtigungs-Erlaubnis nutzbar
            startActivity(Intent(this, AufraeumActivity::class.java))
            return
        }
        if (requestCode == 6) {
            if (granted(Manifest.permission.READ_CONTACTS) && granted(Manifest.permission.READ_CALENDAR)) pickCompare()
            else message("Keine Berechtigung", "Für den Vergleich werden Kontakte und Kalender gelesen.")
            return
        }
        if (requestCode == 7) {
            // Auch ohne Benachrichtigungs-Erlaubnis läuft der Export
            askTarget()
            return
        }
        if (requestCode == 11) {
            if (granted(Manifest.permission.READ_CALL_LOG) && granted(Manifest.permission.WRITE_CALL_LOG)) open(12)
            else message("Keine Berechtigung", "Ohne Zugriff auf die Anrufliste ist keine Wiederherstellung möglich.")
            return
        }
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
        if (denied.isEmpty()) ordnerAbfragen { askPassword() }
        else message(
            "Berechtigung fehlt",
            denied.joinToString("\n") { it.title } +
                "\n\nErlaube sie in den App-Einstellungen oder wähle die Kachel ab. Bei gesperrten Berechtigungen ggf. in der App-Info über das Menü „Eingeschränkte Einstellungen zulassen“ wählen."
        )
    }

    private fun passwordField() = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        hint = "Passwort"
        // Auge rechts: antippen zeigt oder verbirgt das Passwort
        val sz = dp(28)
        val bmp = android.graphics.Bitmap.createBitmap(sz, sz, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(bmp).drawText("👁", 0f, sz * 0.82f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = sz * 0.85f })
        val auge = android.graphics.drawable.BitmapDrawable(resources, bmp).apply { setBounds(0, 0, sz, sz) }
        setCompoundDrawables(null, null, auge, null)
        compoundDrawablePadding = dp(8)
        var sichtbar = false
        setOnTouchListener { v, ev ->
            if (ev.action == android.view.MotionEvent.ACTION_UP && ev.x >= v.width - v.paddingRight - sz - dp(12)) {
                sichtbar = !sichtbar
                val pos = selectionEnd
                inputType = InputType.TYPE_CLASS_TEXT or (if (sichtbar) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD)
                setSelection(pos.coerceAtLeast(0))
                v.performClick()
                true
            } else false
        }
    }

    private fun askPassword() {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        } else askTarget()
    }

    private var anrufPw: CharArray? = null

    /** Pflicht bei gewählter Anrufliste: eigenes Passwort, zweimal eingeben. */
    private fun askCallPassword(error: String? = null) {
        val a = passwordField().apply { hint = "Passwort (Groß-, Kleinbuchstaben, Zahlen)" }
        val b = passwordField().apply { hint = "Passwort wiederholen" }
        val haken = android.widget.CheckBox(this).apply { text = "Ich weiß: Ein vergessenes Passwort lässt sich nicht wiederherstellen."; setTextColor(Ui.INK) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 20), 0); addView(a); addView(b); addView(haken) }
        AlertDialog.Builder(this).setTitle("Passwort für die Anrufliste")
            .setMessage((if (error != null) "$error\n\n" else "") +
                "Die Anrufliste wird nur mit eigenem Passwort gesichert (mindestens 8 Zeichen mit Groß- und Kleinbuchstaben und Zahlen). " +
                "Du brauchst es beim Zurückspielen. Ein vergessenes Passwort lässt sich nicht wiederherstellen.")
            .setView(box)
            .setPositiveButton("Weiter") { _, _ ->
                val p = a.text.toString()
                val f = Anrufe.fehler(p) ?: if (p != b.text.toString()) "Die Eingaben stimmen nicht überein." else if (!haken.isChecked) "Bitte den Hinweis zum vergessenen Passwort bestätigen." else null
                if (f != null) askCallPassword(f) else { anrufPw = p.toCharArray(); askTarget() }
            }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun askTarget() {
        if (items.any { it.on && it.key == "anrufe" } && anrufPw == null) return askCallPassword()
        val field = passwordField()
        AlertDialog.Builder(this).setTitle("ZIP-Passwort (empfohlen)")
            .setMessage("Leer lassen = ohne Schutz. Ein vergessenes Passwort lässt sich nicht wiederherstellen. Zum Öffnen am PC z. B. 7-Zip verwenden.")
            .setView(field)
            .setPositiveButton(if (mehrere) "Zielordner wählen" else "Speicherort wählen") { _, _ ->
                password = field.text.toString().takeIf { it.isNotEmpty() }?.toCharArray()
                @Suppress("DEPRECATION")
                if (mehrere) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 8)
                else startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip").putExtra(Intent.EXTRA_TITLE, "AndroidUmzug_${stamp()}.zip"), 1)
            }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.GERMANY).format(Date())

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

    private var rWa = false
    private var rDat = true

    private fun pickFiles() {
        if (busy || !fileAccess()) return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 20), 0) }
        val dat = android.widget.CheckBox(this).apply { text = "Fotos, Videos und andere Dateien"; isChecked = true; setTextColor(Ui.INK) }
        val wa = android.widget.CheckBox(this).apply { text = "WhatsApp-Ordner (nur wenn WhatsApp noch nicht eingerichtet ist)"; setTextColor(Ui.INK) }
        box.addView(dat); box.addView(wa)
        AlertDialog.Builder(this).setTitle("Was zurücklegen?")
            .setMessage("Gleiche Dateien werden übersprungen, abweichende daneben gelegt „(aus Sicherung)“. Gelöscht oder überschrieben wird nichts. Bei mehreren ZIPs alle auf einmal auswählen.")
            .setView(box)
            .setPositiveButton("ZIP wählen") { _, _ ->
                rDat = dat.isChecked
                rWa = wa.isChecked
                if (!rDat && !rWa) return@setPositiveButton
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 13)
            }
            .setNegativeButton("Abbrechen", null).show()
    }

    private fun pickCalls() {
        if (busy) return
        val need = arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG)
        if (need.all { granted(it) }) open(12) else requestPermissions(need, 11)
    }

    private fun openZip() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 2)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK || data == null || busy) return
        if (requestCode == 6) {
            val clip = data.clipData
            val zips = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri } else listOfNotNull(data.data)
            askZipPassword("Vergleich", "Bei mehreren ZIPs alle auf einmal auswählen.") { pw ->
                val app = applicationContext
                work("Wird verglichen …") { Vergleich.pruefen(app, zips, pw) }
            }
            return
        }
        val uri = data.data ?: return
        if (requestCode == 1) export(uri, false)
        if (requestCode == 8) export(uri, true)
        if (requestCode == 4) {
            Auswahl.ordner.add(uri)
            status.text = "Zusätzliche Ordner im nächsten Export: ${Auswahl.ordner.size}"
        }
        if (requestCode == 5) askZipPassword("Kalender wiederherstellen", "Fehlende Termine kommen in einen neuen lokalen Kalender. Vorhandenes bleibt.") { pw ->
            val app = applicationContext
            work("Termine werden eingetragen …") {
                contentResolver.openInputStream(uri)!!.use { Zusatz.kalenderZurueck(app, it, pw) }
            }
        }
        if (requestCode == 13) {
            val clip = data.clipData
            val zips = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri } else listOfNotNull(data.data)
            askZipPassword("Fotos & Dateien wiederherstellen", "Bei mehreren ZIPs gilt dasselbe Passwort für alle.") { pw ->
                val app = applicationContext
                fun lauf(baum: Baum?, baumWa: Baum?, skip: Boolean) = work("Dateien werden zurückgelegt …") { DateienZurueck.zurueck(app, zips, pw, rWa, rDat, baum, baumWa, skip) { progress(it) } }
                fun los(baum: Baum?, baumWa: Baum?) {
                    var v: DateienZurueck.Vorab? = null
                    work("Prüfe, was schon auf dem Handy liegt …", {
                        val r = v
                        if (r == null || r.schonAnderswo == 0) lauf(baum, baumWa, false)
                        else AlertDialog.Builder(this).setTitle("Schon vorhanden?")
                            .setMessage("${r.schonAnderswo} von ${r.neu} Dateien, die hier noch fehlen, gibt es mit gleichem Namen und gleicher Größe schon an anderer Stelle auf diesem Handy, zum Beispiel:\n\n" +
                                r.beispiele.joinToString("\n") { "• $it" } + "\n\nDiese überspringen? Sonst werden sie trotzdem zurückgelegt.")
                            .setPositiveButton("Überspringen") { _, _ -> lauf(baum, baumWa, true) }
                            .setNegativeButton("Trotzdem zurücklegen") { _, _ -> lauf(baum, baumWa, false) }
                            .setNeutralButton("Abbrechen", null).show()
                    }) {
                        v = DateienZurueck.vorab(app, zips, pw, rWa, rDat, baum, baumWa)
                        ""
                    }
                }
                val b = Baeume.restore
                val w = Baeume.restoreWa
                fun zeigen(baum: Baum, weiter: () -> Unit) {
                    baum.abschluss = weiter
                    Baeume.aktiv = baum
                    startActivity(Intent(this, OrdnerAuswahlActivity::class.java))
                }
                work("ZIP wird gelesen …", {
                    fun schritt2() { if (rWa && w.wurzel.anzahl > 0) zeigen(w) { los(if (rDat) b else null, w) } else los(if (rDat) b else null, null) }
                    if (rDat && b.wurzel.anzahl > 0) zeigen(b) { schritt2() } else schritt2()
                }) {
                    b.aus.clear()
                    w.aus.clear()
                    val (d, wl) = DateienZurueck.liste(app, zips, pw)
                    b.bauen(d)
                    w.bauen(wl)
                    ""
                }
            }
        }
        if (requestCode == 12) askZipPassword("Anrufliste wiederherstellen", "Fehlende Anrufe kommen ins Anrufprotokoll. Vorhandenes bleibt.") { pw ->
            val field = passwordField().apply { hint = "Passwort der Anrufliste" }
            AlertDialog.Builder(this).setTitle("Passwort der Anrufliste").setMessage("Das Passwort, das du beim Sichern für die Anrufliste festgelegt hast.").setView(field)
                .setPositiveButton("Zurückspielen") { _, _ ->
                    val cp = field.text.toString().toCharArray()
                    val app = applicationContext
                    work("Anrufe werden eingetragen …") {
                        contentResolver.openInputStream(uri)!!.use { Anrufe.zurueck(app, it, pw, cp) }
                    }
                }
                .setNegativeButton("Abbrechen", null).show()
        }
        if (requestCode == 2) askZipPassword("Kontakte abgleichen", "Zuerst wird nur verglichen.") { pw ->
            val app = applicationContext
            var roh: Roh? = null
            work("Sicherung wird gelesen …", {
                roh?.let {
                    RestoreActivity.roh = it
                    RestoreActivity.zip = uri
                    RestoreActivity.password = pw
                    startActivity(Intent(this, RestoreActivity::class.java))
                }
            }) {
                roh = contentResolver.openInputStream(uri)!!.use { Abgleich.lesen(it, pw) }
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

    /** Freier Platz auf dem Speicher, auf dem das Ziel liegt; null = unbekannt. */
    private fun freierPlatz(uri: Uri, viele: Boolean): Long? = try {
        if (uri.authority == "com.android.providers.downloads.documents") android.os.StatFs(Dateien.basis().path).availableBytes else
        freierPlatz2(uri, viele)
    } catch (e: Exception) {
        null
    }

    private fun freierPlatz2(uri: Uri, viele: Boolean): Long? = try {
        val id = if (viele) DocumentsContract.getTreeDocumentId(uri) else DocumentsContract.getDocumentId(uri)
        val vol = id.substringBefore(':')
        if (vol == "raw") android.os.StatFs(id.substringAfter(':')).availableBytes
        else if (vol == "primary" || vol == "downloads" || vol == "msf" || vol == "home") android.os.StatFs(Dateien.basis().path).availableBytes
        else {
            val sm = getSystemService(STORAGE_SERVICE) as android.os.storage.StorageManager
            val dir = if (Build.VERSION.SDK_INT >= 30) sm.storageVolumes.firstOrNull { it.uuid.equals(vol, true) }?.directory else null
            (dir ?: java.io.File("/storage/$vol").takeIf { it.isDirectory })?.let { android.os.StatFs(it.path).availableBytes }
        }
    } catch (e: Exception) {
        null
    }

    /** Prüft vor dem Start, ob das Ziel genug Platz hat, und warnt sonst. */
    private fun export(uri: Uri, viele: Boolean) {
        val chosen = items.filter { it.on }.map { it.key }.toSet()
        val app = applicationContext
        var noetig = 0L
        var frei: Long? = null
        work("⏳ Arbeitet … Dateien werden gezählt und der Platz geprüft", {
            val f = frei
            if (f == null || noetig <= f * 0.95) AlertDialog.Builder(this).setTitle("Bereit zum Sichern")
                .setMessage("Gesichert werden bis zu ${Dateien.gb(noetig)}." + (if (f != null) "\nFrei auf dem Ziel: ${Dateien.gb(f)}." else "\nDer freie Platz auf dem Ziel ist nicht bekannt.") +
                    "\n\nDanach läuft die Sicherung im Hintergrund. Fortschritt steht oben auf der Startseite.")
                .setPositiveButton("Los") { _, _ -> exportStart(uri, viele) }
                .setNegativeButton("Abbrechen", null).show()
            else AlertDialog.Builder(this).setTitle("Zu wenig Platz?")
                .setMessage("Gesichert werden bis zu ${Dateien.gb(noetig)}, auf dem Ziel sind nur ${Dateien.gb(f)} frei. Fotos und Videos lassen sich in der ZIP kaum verkleinern.\n\n" +
                    "Besser: einen Speicher mit mehr Platz als Ziel wählen oder weniger Ordner auswählen.")
                .setPositiveButton("Abbrechen", null)
                .setNegativeButton("Trotzdem starten") { _, _ -> exportStart(uri, viele) }
                .show()
        }) {
            frei = freierPlatz(uri, viele)
            val list = Dateien.sammeln(app, "whatsapp" in chosen, "dateien" in chosen, null, filter = true)
            noetig = list.filter { it.name !in Auswahl.ausgeschlossen }.sumOf { it.size }
            ""
        }
    }

    private fun exportStart(uri: Uri, viele: Boolean) {
        val chosen = items.filter { it.on }.map { it.key }.toSet()
        ExportService.job = ExportJob(uri, viele, password, chosen, nurNeu, stamp(), if ("anrufe" in chosen) anrufPw else null)
        anrufPw = null
        ExportService.abbruch = false
        ExportService.running = true
        ExportService.result = null
        ExportService.status = "Export startet …"
        busy = true
        startForegroundService(Intent(this, ExportService::class.java))
        status.text = "Export läuft im Hintergrund …"
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, 500)
    }
}
