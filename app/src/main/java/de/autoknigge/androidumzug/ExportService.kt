package de.autoknigge.androidumzug

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.DocumentsContract
import net.lingala.zip4j.io.inputstream.ZipInputStream
import java.io.File

class ExportJob(
    val ziel: Uri, val mehrere: Boolean, val password: CharArray?,
    val chosen: Set<String>, val nurNeu: Boolean, val stempel: String,
    val anrufPw: CharArray? = null
)

class ExportService : Service() {
    companion object {
        var job: ExportJob? = null
        @Volatile var running = false
        @Volatile var abbruch = false
        @Volatile var status = ""
        @Volatile var result: String? = null
        private const val TEIL = 3_800_000_000L // unter der 4-GB-Grenze von FAT32
    }

    private class Teil(val uri: Uri, val zip: Zip) {
        var bytes = 0L
        var offen = true
        fun close() { if (offen) { offen = false; zip.close() } }
    }

    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(text: String, done: Boolean): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "export").setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(getString(R.string.app_name)).setContentText(text).setContentIntent(open)
            .setOngoing(!done).setOnlyAlertOnce(true).build()
    }

    private fun progress(text: String) {
        status = text
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, notification(text, false))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val j = job
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(NotificationChannel("export", "Export", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification("Export läuft", false), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(1, notification("Export läuft", false))
        if (j == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        job = null
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "androidumzug:export").apply { acquire(6 * 60 * 60 * 1000L) }
        Thread {
            val text = try {
                export(j)
            } catch (e: Throwable) {
                "Abgebrochen: ${e.message ?: e.javaClass.simpleName}"
            }
            result = text
            running = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(2, notification(text.lineSequence().first(), true))
            wake?.let { if (it.isHeld) it.release() }
            stopSelf()
        }.start()
        return START_NOT_STICKY
    }

    private fun export(j: ExportJob): String {
        val app = applicationContext
        val report = Report()
        val teile = ArrayList<Teil>()
        fun stopp() { if (abbruch) throw IllegalStateException("Export von dir gestoppt. Die unvollständigen ZIP-Dateien wurden gelöscht.") }

        fun neu(suffix: String): Teil {
            val uri = if (!j.mehrere) j.ziel else {
                val dir = DocumentsContract.buildDocumentUriUsingTree(j.ziel, DocumentsContract.getTreeDocumentId(j.ziel))
                DocumentsContract.createDocument(contentResolver, dir, "application/zip", "AndroidUmzug_${j.stempel}_$suffix.zip")
                    ?: throw IllegalStateException("Datei im Zielordner nicht anlegbar")
            }
            return Teil(uri, Zip(contentResolver.openOutputStream(uri, "w")!!, j.password)).also { teile.add(it) }
        }

        try {
            val daten = neu("Daten")
            val zip = daten.zip
            fun part(key: String, title: String, job: () -> Unit) {
                stopp()
                if (key !in j.chosen) return
                progress("Exportiere $title …")
                try { job() } catch (e: java.io.IOException) { throw e } catch (e: Exception) { report.error("$title: ${e.message}") }
            }
            part("kontakte", "Kontakte") { Daten.contacts(app, zip, report) }
            part("kalender", "Kalender") { Daten.calendar(app, zip, report) }
            part("anrufe", "Anrufliste") { Anrufe.sichern(app, zip, report, j.anrufPw) }
            part("toene", "Klingeltöne") { Geraet.toene(app, zip, report) }
            part("hintergrund", "Hintergrundbild") { Geraet.hintergrund(app, zip, report) }
            part("einstellungen", "Einstellungen") { Geraet.einstellungen(app, zip, report) }
            part("bluetooth", "Bluetooth") { Zusatz.bluetooth(app, zip, report) }
            part("apps", "App-Liste") { Daten.apps(app, zip, report) }
            part("notizen", "Notizen") { Notizen.export(app, zip, report) }

            progress("Dateien werden gesucht …")
            val gemerkt = File(filesDir, "exportiert.tsv")
            val alt = if (gemerkt.exists()) gemerkt.readLines().toHashSet() else HashSet()
            val alle = Dateien.sammeln(app, "whatsapp" in j.chosen, "dateien" in j.chosen, report, filter = true)
            var liste = alle.filter { it.name !in Auswahl.ausgeschlossen }
            if (liste.size < alle.size) report.add("Von dir abgewählt: ${alle.size - liste.size} Dateien")
            if (j.nurNeu) {
                val vorher = liste.size
                liste = liste.filter { it.key !in alt }
                report.add("Nur neue Dateien: ${liste.size}, schon früher exportiert: ${vorher - liste.size}")
            }
            val manifest = StringBuilder()
            val fertig = ArrayList<String>()
            val aktuell = HashMap<String, Teil>()
            val nummer = HashMap<String, Int>()
            var bytes = 0L
            for (e in liste) {
                stopp()
                // Erst öffnen: eine nicht lesbare Datei darf den Export nicht abbrechen.
                val input = try { e.open() } catch (x: Exception) {
                    report.error(e.name)
                    continue
                }
                input.use { stream ->
                    var teil = daten
                    if (j.mehrere) {
                        var t = aktuell[e.gruppe]
                        if (t == null || (t.bytes > 0 && t.bytes + e.size > TEIL)) {
                            t?.close()
                            val n = (nummer[e.gruppe] ?: 0) + 1
                            nummer[e.gruppe] = n
                            t = neu("${e.gruppe}_$n")
                            aktuell[e.gruppe] = t
                        }
                        teil = t
                    }
                    teil.zip.add(e.name, stream, e.size)
                    teil.bytes += e.size
                }
                manifest.append(e.name).append('\t').append(e.size).append('\n')
                fertig.add(e.key)
                bytes += e.size
                if (fertig.size % 20 == 0) progress("${fertig.size} von ${liste.size} Dateien gepackt …")
            }
            report.add("Dateien: ${fertig.size} (${Dateien.gb(bytes)})")

            // Weggelassene Duplikate nachvollziehbar machen
            val weg = Auswahl.duplikate.flatMap { g ->
                val behalten = g.filter { it.name !in Auswahl.ausgeschlossen }.joinToString(", ") { it.name }
                g.filter { it.name in Auswahl.ausgeschlossen }.map { "${it.name}  ->  enthalten als: ${behalten.ifEmpty { "(nicht mitgenommen)" }}" }
            }
            if (weg.isNotEmpty()) zip.text("Duplikate.txt", weg.joinToString("\r\n"))
            zip.text("Manifest.tsv", manifest.toString())
            zip.text("Anleitung.txt", "﻿" + Anleitung.text())
            zip.text("Pruefbericht.txt", report.toString())
            teile.forEach { it.close() }

            // Kontrolle: jede ZIP vollständig zurücklesen (prüft die Prüfsummen)
            teile.forEachIndexed { i, t ->
                stopp()
                progress("Prüfe ZIP ${i + 1} von ${teile.size} …")
                var n = 0
                val buffer = ByteArray(65536)
                ZipInputStream(contentResolver.openInputStream(t.uri)!!, j.password).use { z ->
                    while (z.nextEntry != null) {
                        while (z.read(buffer) >= 0) { /* nur lesen */ }
                        n++
                    }
                }
                if (n != t.zip.count) throw IllegalStateException("ZIP-Prüfung fehlgeschlagen: $n von ${t.zip.count} Einträgen lesbar")
            }
            gemerkt.writeText((alt + fertig).joinToString("\n"))
        } catch (e: Throwable) {
            // Unvollständige oder fehlerhafte ZIPs nicht liegen lassen
            teile.forEach {
                try { it.close() } catch (x: Exception) {}
                try { DocumentsContract.deleteDocument(contentResolver, it.uri) } catch (x: Exception) {}
            }
            throw e
        }
        return "ZIP-Prüfung bestanden (${teile.size} Datei(en)).\n\n" +
            report.toString().lines().take(30).joinToString("\n") + "\n\nVollständig in Pruefbericht.txt."
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        result = "Abgebrochen: Android hat die Hintergrundzeit beendet."
        running = false
        stopSelf()
    }
}
