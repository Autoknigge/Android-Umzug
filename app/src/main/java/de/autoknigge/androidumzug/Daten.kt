package de.autoknigge.androidumzug

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds as K
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.util.Base64
import net.lingala.zip4j.io.inputstream.ZipInputStream
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Schreibt Einträge in die ZIP-Datei, auf Wunsch AES-verschlüsselt. */
class Zip(out: OutputStream, password: CharArray?) : AutoCloseable {
    private val encrypt = password != null
    private val zip = if (password != null) ZipOutputStream(out, password) else ZipOutputStream(out)

    private fun params(name: String) = ZipParameters().apply {
        fileNameInZip = name
        compressionMethod = CompressionMethod.DEFLATE
        if (encrypt) {
            isEncryptFiles = true
            encryptionMethod = EncryptionMethod.AES
        }
    }

    fun add(name: String, input: InputStream) {
        zip.putNextEntry(params(name))
        try {
            input.copyTo(zip, 65536)
        } finally {
            zip.closeEntry()
        }
    }

    fun text(name: String, s: String) = add(name, s.byteInputStream())

    override fun close() = zip.close()
}

class Report {
    val lines = ArrayList<String>()
    val errors = ArrayList<String>()
    fun add(s: String) { lines.add(s) }
    fun error(s: String) { errors.add(s) }
    override fun toString(): String = buildString {
        appendLine("PRÜFBERICHT")
        lines.forEach { appendLine(it) }
        appendLine()
        appendLine("Nicht lesbar / Fehler: ${errors.size}")
        errors.forEach { appendLine("- $it") }
    }
}

object Daten {

    private fun Cursor.toJson(): JSONObject {
        val o = JSONObject()
        for (i in 0 until columnCount) when (getType(i)) {
            Cursor.FIELD_TYPE_NULL -> {}
            Cursor.FIELD_TYPE_BLOB -> o.put(getColumnName(i), JSONObject().put("base64", Base64.encodeToString(getBlob(i), Base64.NO_WRAP)))
            Cursor.FIELD_TYPE_INTEGER -> o.put(getColumnName(i), getLong(i))
            else -> o.put(getColumnName(i), getString(i))
        }
        return o
    }

    private fun rows(c: Context, uri: Uri, selection: String? = null, args: Array<String>? = null): List<JSONObject> {
        val cur = c.contentResolver.query(uri, null, selection, args, null) ?: throw IllegalStateException("Keine Antwort vom System")
        return cur.use { val list = ArrayList<JSONObject>(); while (it.moveToNext()) list.add(it.toJson()); list }
    }

    /** CSV-Feld; verhindert, dass Excel Inhalte als Formel ausführt. */
    private fun csv(s: String): String {
        val safe = if (s.startsWith("=") || s.startsWith("@")) "'$s" else s
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    private fun label(c: Context, mime: String, d: JSONObject): String {
        val type = d.optInt("data2", 0)
        val custom = d.optString("data3", "")
        return when (mime) {
            K.Phone.CONTENT_ITEM_TYPE -> K.Phone.getTypeLabel(c.resources, type, custom).toString()
            K.Email.CONTENT_ITEM_TYPE -> K.Email.getTypeLabel(c.resources, type, custom).toString()
            K.StructuredPostal.CONTENT_ITEM_TYPE -> K.StructuredPostal.getTypeLabel(c.resources, type, custom).toString()
            else -> ""
        }
    }

    fun contacts(c: Context, zip: Zip, report: Report) {
        val data = rows(c, Data.CONTENT_URI).groupBy { it.optLong(Data.RAW_CONTACT_ID) }
        val raws = rows(c, RawContacts.CONTENT_URI, "${RawContacts.DELETED}=0")
        val all = JSONArray()
        val table = StringBuilder("﻿Kontakt;Art;Bezeichnung;Wert\r\n")
        var phones = 0
        var labels = 0
        val kinds = mapOf(
            K.Phone.CONTENT_ITEM_TYPE to "Telefon", K.Email.CONTENT_ITEM_TYPE to "E-Mail",
            K.StructuredPostal.CONTENT_ITEM_TYPE to "Adresse", K.Note.CONTENT_ITEM_TYPE to "Notiz",
            K.Organization.CONTENT_ITEM_TYPE to "Firma", K.Website.CONTENT_ITEM_TYPE to "Webseite"
        )
        for (raw in raws) {
            val id = raw.optLong(RawContacts._ID)
            val name = raw.optString("display_name", "")
            val list = JSONArray()
            for (d in data[id].orEmpty()) {
                list.put(d)
                val mime = d.optString(Data.MIMETYPE)
                val kind = kinds[mime] ?: continue
                val l = label(c, mime, d)
                if (mime == K.Phone.CONTENT_ITEM_TYPE) {
                    phones++
                    if (d.optInt("data2", -1) == 0 && d.optString("data3", "").isNotEmpty()) labels++
                }
                table.append(listOf(name, kind, l, d.optString("data1", "")).joinToString(";") { csv(it) }).append("\r\n")
            }
            val o = JSONObject().put("name", name).put("konto", raw.optString(RawContacts.ACCOUNT_TYPE, "")).put("daten", list)
            try {
                val photo = Uri.withAppendedPath(ContentUris.withAppendedId(RawContacts.CONTENT_URI, id), RawContacts.DisplayPhoto.CONTENT_DIRECTORY)
                c.contentResolver.openAssetFileDescriptor(photo, "r")?.use { fd ->
                    o.put("foto", Base64.encodeToString(fd.createInputStream().readBytes(), Base64.NO_WRAP))
                }
            } catch (e: Exception) {
                // kein großes Foto vorhanden; das kleine steckt in den Daten
            }
            all.put(o)
        }
        zip.text("Kontakte/kontakte.json", JSONObject().put("version", 1).put("kontakte", all).toString())
        zip.text("Kontakte/kontakte.csv", table.toString())
        try {
            zip.text("Kontakte/gruppen.json", JSONArray(rows(c, ContactsContract.Groups.CONTENT_URI)).toString())
        } catch (e: Exception) {
            report.error("Kontaktgruppen: ${e.message}")
        }
        // VCF für andere Geräte
        val vcf = File.createTempFile("kontakte", ".vcf", c.cacheDir)
        try {
            var failed = 0
            vcf.outputStream().use { out ->
                c.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, null)?.use { cur ->
                    while (cur.moveToNext()) {
                        try {
                            val u = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, cur.getString(0))
                            c.contentResolver.openAssetFileDescriptor(u, "r")?.use { it.createInputStream().copyTo(out) }
                        } catch (e: Exception) {
                            failed++
                        }
                    }
                }
            }
            vcf.inputStream().use { zip.add("Kontakte/kontakte.vcf", it) }
            if (failed > 0) report.error("$failed Kontakte fehlen in der VCF (JSON und CSV prüfen)")
        } finally {
            vcf.delete()
        }
        report.add("Kontakt-Einträge: ${raws.size}, Telefonnummern: $phones, eigene Bezeichnungen: $labels")
    }

    private val restorable = setOf(
        K.StructuredName.CONTENT_ITEM_TYPE, K.Phone.CONTENT_ITEM_TYPE, K.Email.CONTENT_ITEM_TYPE,
        K.StructuredPostal.CONTENT_ITEM_TYPE, K.Organization.CONTENT_ITEM_TYPE, K.Note.CONTENT_ITEM_TYPE,
        K.Website.CONTENT_ITEM_TYPE, K.Im.CONTENT_ITEM_TYPE, K.Nickname.CONTENT_ITEM_TYPE,
        K.Event.CONTENT_ITEM_TYPE, K.Relation.CONTENT_ITEM_TYPE, K.SipAddress.CONTENT_ITEM_TYPE
    )

    /** Liest kontakte.json aus der ZIP und legt die Kontakte lokal auf dem Gerät neu an. */
    fun restore(c: Context, input: InputStream, password: CharArray?): String {
        var json: String? = null
        ZipInputStream(input, password).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.fileName == "Kontakte/kontakte.json") {
                    json = z.readBytes().toString(Charsets.UTF_8)
                    break
                }
            }
        }
        val list = JSONObject(json ?: throw IllegalStateException("Keine Kontaktsicherung in dieser ZIP")).getJSONArray("kontakte")
        var ok = 0
        var failed = 0
        var skipped = 0
        for (i in 0 until list.length()) {
            val contact = list.getJSONObject(i)
            val ops = ArrayList<ContentProviderOperation>()
            ops.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, null).withValue(RawContacts.ACCOUNT_NAME, null).build())
            fun row(mime: String) = ContentProviderOperation.newInsert(Data.CONTENT_URI)
                .withValueBackReference(Data.RAW_CONTACT_ID, 0).withValue(Data.MIMETYPE, mime)
            val data = contact.getJSONArray("daten")
            var smallPhoto: String? = null
            for (j in 0 until data.length()) {
                val d = data.getJSONObject(j)
                val mime = d.optString(Data.MIMETYPE)
                if (mime == K.Photo.CONTENT_ITEM_TYPE) {
                    smallPhoto = d.optJSONObject("data15")?.optString("base64")
                    continue
                }
                if (mime == K.GroupMembership.CONTENT_ITEM_TYPE) continue
                if (mime !in restorable) { skipped++; continue }
                val b = row(mime)
                for (n in 1..14) {
                    // Bei Namen setzt das System den Anzeigenamen aus den Teilen selbst zusammen.
                    val key = "data$n"
                    if (d.has(key)) b.withValue(key, d.get(key))
                }
                b.withValue(Data.IS_PRIMARY, d.optInt(Data.IS_PRIMARY, 0))
                ops.add(b.build())
            }
            val photo = contact.optString("foto", "").ifEmpty { smallPhoto ?: "" }
            if (photo.isNotEmpty()) {
                ops.add(row(K.Photo.CONTENT_ITEM_TYPE).withValue(K.Photo.PHOTO, Base64.decode(photo, Base64.NO_WRAP)).build())
            }
            try {
                c.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                ok++
            } catch (e: Exception) {
                failed++
            }
        }
        return "Wiederhergestellt: $ok Kontakt-Einträge\nFehlgeschlagen: $failed\n" +
            "Übersprungene Sonderfelder fremder Apps: $skipped"
    }

    private fun table(c: Context, zip: Zip, report: Report, uri: Uri, file: String, title: String) {
        val list = rows(c, uri)
        zip.text(file, JSONArray(list).toString(1))
        report.add("$title: ${list.size}")
    }

    fun calendar(c: Context, zip: Zip, report: Report) {
        table(c, zip, report, CalendarContract.Calendars.CONTENT_URI, "Kalender/kalender.json", "Kalender")
        table(c, zip, report, CalendarContract.Events.CONTENT_URI, "Kalender/termine.json", "Termine")
    }

    fun sms(c: Context, zip: Zip, report: Report) =
        table(c, zip, report, Uri.parse("content://sms"), "SMS/sms.json", "SMS (ohne MMS)")

    fun calls(c: Context, zip: Zip, report: Report) =
        table(c, zip, report, CallLog.Calls.CONTENT_URI, "Anrufe/anrufliste.json", "Anrufe")

    fun apps(c: Context, zip: Zip, report: Report) {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val list = c.packageManager.queryIntentActivities(i, 0)
            .map { "${it.loadLabel(c.packageManager)} (${it.activityInfo.packageName})" }.distinct().sorted()
        zip.text("Apps/installierte_apps.txt", list.joinToString("\r\n"))
        report.add("Apps in der Liste: ${list.size}")
    }

    /** Packt einen Ordner rekursiv. Eigene Export-Dateien werden ausgelassen. */
    fun folder(dir: File, base: File, zip: Zip, report: Report, skip: Set<File>, progress: (Int) -> Unit, count: LongArray) {
        val children = dir.listFiles()
        if (children == null) {
            report.error("Ordner ${dir.relativeTo(base).path}")
            return
        }
        for (f in children) {
            if (f in skip) continue
            // Verknüpfungen nicht verfolgen (Endlosschleifen)
            if (java.nio.file.Files.isSymbolicLink(f.toPath())) continue
            if (f.isDirectory) {
                folder(f, base, zip, report, skip, progress, count)
            } else {
                if (f.name.startsWith("AndroidUmzug_") && f.name.endsWith(".zip")) continue
                // Erst öffnen: eine nicht lesbare Datei darf den Export nicht abbrechen.
                val input = try { f.inputStream() } catch (e: Exception) {
                    report.error(f.relativeTo(base).path)
                    continue
                }
                // Fehler beim Schreiben (z. B. Speicher voll) brechen bewusst alles ab.
                input.use { zip.add("Dateien/" + f.relativeTo(base).path, it) }
                count[0]++
                count[1] += f.length()
                if (count[0] % 20L == 0L) progress(count[0].toInt())
            }
        }
    }
}
