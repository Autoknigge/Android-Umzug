package de.autoknigge.androidumzug

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import net.lingala.zip4j.io.inputstream.ZipInputStream
import java.io.InputStream

/** Klingeltöne, Hintergrundbild und einige lesbare Einstellungen. */
object Geraet {
    private val arten = listOf(
        Triple("anruf", RingtoneManager.TYPE_RINGTONE, "Ringtones"),
        Triple("benachrichtigung", RingtoneManager.TYPE_NOTIFICATION, "Notifications"),
        Triple("wecksignal", RingtoneManager.TYPE_ALARM, "Alarms")
    )

    /** Kopiert einen Ton in die ZIP und liefert den Dateinamen darin ("" = nicht lesbar). */
    fun ton(c: Context, zip: Zip, uri: Uri, prefix: String, report: Report): String = try {
        var name = "ton"
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        val file = prefix + "__" + name.replace('/', '_')
        c.contentResolver.openInputStream(uri)!!.use { zip.add("Klingeltoene/$file", it) }
        file
    } catch (e: java.io.IOException) {
        report.error("Ton $prefix nicht lesbar")
        ""
    } catch (e: Exception) {
        report.error("Ton $prefix nicht lesbar")
        ""
    }

    fun toene(c: Context, zip: Zip, report: Report) {
        var n = 0
        for ((name, type, _) in arten) {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(c, type) ?: continue
            if (ton(c, zip, uri, name, report).isNotEmpty()) n++
        }
        report.add("Standard-Töne gesichert: $n")
    }

    fun hintergrund(c: Context, zip: Zip, report: Report) {
        var n = 0
        for ((name, flag) in listOf("start" to WallpaperManager.FLAG_SYSTEM, "sperre" to WallpaperManager.FLAG_LOCK)) {
            try {
                val fd = WallpaperManager.getInstance(c).getWallpaperFile(flag) ?: continue
                ParcelFileDescriptor.AutoCloseInputStream(fd).use { zip.add("Hintergrund/$name.img", it) }
                n++
            } catch (e: SecurityException) {
                report.error("Hintergrundbild ($name) von Android gesperrt")
            }
        }
        report.add("Hintergrundbilder gesichert: $n")
    }

    fun einstellungen(c: Context, zip: Zip, report: Report) {
        val r = c.contentResolver
        val audio = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        fun sys(k: String) = Settings.System.getString(r, k) ?: "unbekannt"
        val text = listOf(
            "Zum Nachschlagen (wird nicht automatisch eingestellt):",
            "Helligkeit (0-255): ${sys(Settings.System.SCREEN_BRIGHTNESS)}",
            "Bildschirm aus nach (ms): ${sys(Settings.System.SCREEN_OFF_TIMEOUT)}",
            "Automatisch drehen (1 = an): ${sys(Settings.System.ACCELEROMETER_ROTATION)}",
            "Schriftgröße (Faktor): ${c.resources.configuration.fontScale}",
            "Klingelmodus (0 stumm, 1 Vibration, 2 normal): ${audio.ringerMode}",
            "Lautstärke Klingelton: ${audio.getStreamVolume(AudioManager.STREAM_RING)}",
            "Lautstärke Medien: ${audio.getStreamVolume(AudioManager.STREAM_MUSIC)}",
            "Lautstärke Wecker: ${audio.getStreamVolume(AudioManager.STREAM_ALARM)}"
        ).joinToString("\r\n")
        zip.text("Einstellungen/einstellungen.txt", text)
        report.add("Einstellungsliste erstellt")
    }

    private fun speichern(c: Context, input: InputStream, name: String, ordner: String): Uri {
        val sammlung = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        // Schon vorhanden? Dann nicht doppelt anlegen.
        c.contentResolver.query(sammlung, arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(name), null)?.use {
            if (it.moveToFirst()) return android.content.ContentUris.withAppendedId(sammlung, it.getLong(0))
        }
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$ordner/AndroidUmzug")
            put(MediaStore.Audio.Media.IS_RINGTONE, ordner == "Ringtones")
            put(MediaStore.Audio.Media.IS_NOTIFICATION, ordner == "Notifications")
            put(MediaStore.Audio.Media.IS_ALARM, ordner == "Alarms")
        }
        val uri = c.contentResolver.insert(sammlung, v)!!
        c.contentResolver.openOutputStream(uri)!!.use { input.copyTo(it) }
        return uri
    }

    /** Töne aus der ZIP ablegen (ab Android 10). Schlüssel = Dateiname in der ZIP. */
    fun toeneAblegen(c: Context, input: InputStream, password: CharArray?): Map<String, Uri> {
        val result = HashMap<String, Uri>()
        if (Build.VERSION.SDK_INT < 29) return result
        ZipInputStream(input, password).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.fileName.startsWith("Klingeltoene/")) continue
                val file = e.fileName.substringAfter('/')
                val prefix = file.substringBefore("__")
                val ordner = arten.firstOrNull { it.first == prefix }?.third ?: "Ringtones"
                try {
                    result[file] = speichern(c, z, file.substringAfter("__"), ordner)
                } catch (x: Exception) {
                    // einzelner Ton fehlt, Rest weiter
                }
            }
        }
        return result
    }

    fun uebernehmen(c: Context, open: () -> InputStream, password: CharArray?): String {
        val out = ArrayList<String>()
        val toene = toeneAblegen(c, open(), password)
        for ((name, type, _) in arten) {
            val uri = toene.entries.firstOrNull { it.key.startsWith("${name}__") }?.value ?: continue
            if (Settings.System.canWrite(c)) {
                RingtoneManager.setActualDefaultRingtoneUri(c, type, uri)
                out.add("Ton gesetzt: $name")
            } else out.add("Ton gespeichert, bitte selbst auswählen: $name")
        }
        ZipInputStream(open(), password).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val flag = when (e.fileName) {
                    "Hintergrund/start.img" -> WallpaperManager.FLAG_SYSTEM
                    "Hintergrund/sperre.img" -> WallpaperManager.FLAG_LOCK
                    else -> continue
                }
                // Erst vollständig lesen: setStream schließt oder verändert sonst den ZIP-Strom.
                val bytes = z.readBytes()
                try {
                    WallpaperManager.getInstance(c).setStream(bytes.inputStream(), null, true, flag)
                    out.add("Hintergrund gesetzt: ${e.fileName.substringAfter('/')}")
                } catch (x: Exception) {
                    out.add("Hintergrund nicht setzbar: ${x.message}")
                }
            }
        }
        return if (out.isEmpty()) "In dieser ZIP sind keine übernehmbaren Töne oder Hintergründe (Töne erst ab Android 10)."
        else out.joinToString("\n")
    }
}
