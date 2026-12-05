package de.autoknigge.androidumzug

import android.bluetooth.BluetoothManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import android.provider.ContactsContract.RawContacts
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import net.lingala.zip4j.io.inputstream.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.TimeZone

/** Zusätzliche Ordner/SD-Karte, Bluetooth-Liste, Konten-Übersicht, Kalender zurückspielen. */
object Zusatz {

    /** Packt einen vom Nutzer gewählten Ordner (auch SD-Karte oder USB). */
    fun baum(c: Context, tree: Uri, zip: Zip, prefix: String, report: Report, count: LongArray, progress: (Int) -> Unit) {
        val seen = HashSet<String>()
        fun walk(id: String, path: String) {
            if (!seen.add(id)) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
            val cursor = c.contentResolver.query(children, columns, null, null, null)
            if (cursor == null) {
                report.error("Ordner $path")
                return
            }
            cursor.use {
                while (it.moveToNext()) {
                    val child = it.getString(0)
                    val name = (it.getString(1) ?: "datei").replace('/', '_')
                    if (it.getString(2) == Document.MIME_TYPE_DIR) {
                        walk(child, "$path/$name")
                    } else {
                        if (name.startsWith("AndroidUmzug_") && name.endsWith(".zip")) continue
                        val input = try {
                            c.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, child))!!
                        } catch (e: Exception) {
                            report.error("$path/$name")
                            continue
                        }
                        input.use { s -> zip.add("$path/$name", s) }
                        count[0]++
                        count[1] += it.getLong(3)
                        if (count[0] % 20L == 0L) progress(count[0].toInt())
                    }
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), prefix)
    }

    fun bluetooth(c: Context, zip: Zip, report: Report) {
        val adapter = (c.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) {
            report.error("Bluetooth ist aus: Geräteliste nicht erstellt (einschalten und erneut exportieren)")
            return
        }
        val names = adapter.bondedDevices.orEmpty().map { it.name ?: "(ohne Namen)" }.sorted()
        zip.text("Einstellungen/bluetooth_geraete.txt", "Zum Neukoppeln:\r\n" + names.joinToString("\r\n"))
        report.add("Gekoppelte Bluetooth-Geräte: ${names.size}")
    }

    fun kontaktKonten(c: Context, report: Report) {
        Daten.rows(c, RawContacts.CONTENT_URI, "${RawContacts.DELETED}=0")
            .groupingBy { it.optString(RawContacts.ACCOUNT_NAME, "nur Gerät") + " (" + it.optString(RawContacts.ACCOUNT_TYPE, "lokal") + ")" }
            .eachCount().forEach { (konto, n) -> report.add("  Kontakte in $konto: $n") }
    }

    fun kalenderKonten(c: Context, report: Report) {
        val events = Daten.rows(c, Events.CONTENT_URI, "${Events.DELETED}=0").groupingBy { it.optLong(Events.CALENDAR_ID) }.eachCount()
        Daten.rows(c, Calendars.CONTENT_URI).forEach {
            report.add("  Termine in ${it.optString(Calendars.CALENDAR_DISPLAY_NAME)} / ${it.optString(Calendars.ACCOUNT_NAME)}: ${events[it.optLong(Calendars._ID)] ?: 0}")
        }
    }

    private const val LOCAL_NAME = "Android Umzug"

    private fun lokalerKalender(c: Context): Long {
        Daten.rows(c, Calendars.CONTENT_URI).firstOrNull {
            it.optString(Calendars.ACCOUNT_NAME) == LOCAL_NAME && it.optString(Calendars.ACCOUNT_TYPE) == CalendarContract.ACCOUNT_TYPE_LOCAL
        }?.let { return it.optLong(Calendars._ID) }
        val uri = Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, LOCAL_NAME)
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build()
        val v = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, LOCAL_NAME)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, LOCAL_NAME)
            put(Calendars.CALENDAR_DISPLAY_NAME, LOCAL_NAME)
            put(Calendars.CALENDAR_COLOR, 0xFF2F6B4F.toInt())
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, LOCAL_NAME)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
        }
        return ContentUris.parseId(c.contentResolver.insert(uri, v)!!)
    }

    private fun schluessel(o: JSONObject) = o.optString(Events.TITLE) + "|" + o.optLong(Events.DTSTART)

    /** Fehlende Termine in einen eigenen lokalen Kalender eintragen. Vorhandenes bleibt unberührt. */
    fun kalenderZurueck(c: Context, input: InputStream, password: CharArray?): String {
        val files = HashMap<String, String>()
        ZipInputStream(input, password).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.fileName.startsWith("Kalender/")) files[e.fileName] = z.readBytes().toString(Charsets.UTF_8)
            }
        }
        fun list(name: String): List<JSONObject> {
            val a = JSONArray(files["Kalender/$name"] ?: "[]")
            return (0 until a.length()).map { a.getJSONObject(it) }
        }
        if ("Kalender/termine.json" !in files) throw IllegalStateException("Keine Kalendersicherung in dieser ZIP")
        // Nur eigene Kalender, keine Feiertags- oder Geburtstagskalender
        val eigene = list("kalender.json").filter { it.optInt(Calendars.CALENDAR_ACCESS_LEVEL) >= Calendars.CAL_ACCESS_CONTRIBUTOR }
            .map { it.optLong(Calendars._ID) }.toSet()
        val reminders = list("erinnerungen.json").groupBy { it.optLong(Reminders.EVENT_ID) }
        val vorhanden = Daten.rows(c, Events.CONTENT_URI, "${Events.DELETED}=0").map { schluessel(it) }.toHashSet()
        var neu = 0
        var da = 0
        var ausnahmen = 0
        var fehler = 0
        var calendar = -1L
        for (e in list("termine.json")) {
            if (e.optInt(Events.DELETED) == 1 || e.optLong(Events.CALENDAR_ID) !in eigene || !e.has(Events.DTSTART)) continue
            if (e.has(Events.ORIGINAL_ID) || e.has(Events.ORIGINAL_SYNC_ID)) { ausnahmen++; continue }
            if (!vorhanden.add(schluessel(e))) { da++; continue }
            try {
                if (calendar < 0) calendar = lokalerKalender(c)
                val v = ContentValues().apply { put(Events.CALENDAR_ID, calendar) }
                for (k in listOf(Events.TITLE, Events.DESCRIPTION, Events.EVENT_LOCATION, Events.EVENT_TIMEZONE, Events.DURATION,
                    Events.RRULE, Events.RDATE, Events.EXRULE, Events.EXDATE)) {
                    if (e.has(k)) v.put(k, e.getString(k))
                }
                if (!e.has(Events.EVENT_TIMEZONE)) v.put(Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                v.put(Events.DTSTART, e.getLong(Events.DTSTART))
                if (!e.has(Events.RRULE) && !e.has(Events.RDATE)) {
                    v.remove(Events.DURATION)
                    v.put(Events.DTEND, e.optLong(Events.DTEND, e.getLong(Events.DTSTART)))
                }
                v.put(Events.ALL_DAY, e.optInt(Events.ALL_DAY))
                val id = ContentUris.parseId(c.contentResolver.insert(Events.CONTENT_URI, v)!!)
                neu++
                for (r in reminders[e.optLong(Events._ID)].orEmpty()) {
                    c.contentResolver.insert(Reminders.CONTENT_URI, ContentValues().apply {
                        put(Reminders.EVENT_ID, id)
                        put(Reminders.MINUTES, r.optInt(Reminders.MINUTES))
                        put(Reminders.METHOD, r.optInt(Reminders.METHOD))
                    })
                }
            } catch (x: Exception) {
                fehler++
            }
        }
        return "Neue Termine im Kalender „$LOCAL_NAME“: $neu\nSchon vorhanden: $da\n" +
            "Nicht übernommen (geänderte Einzeltermine einer Serie): $ausnahmen\nFehler: $fehler\n\nBitte Serientermine stichprobenartig prüfen."
    }
}
