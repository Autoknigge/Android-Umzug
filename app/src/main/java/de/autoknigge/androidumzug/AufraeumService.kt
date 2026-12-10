package de.autoknigge.androidumzug

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** Führt Suche, Verschieben und Zurücklegen im Hintergrund aus. */
class AufraeumService : Service() {
    companion object {
        var job: ((Context, (String) -> Unit) -> String)? = null
        @Volatile var running = false
        @Volatile var abbruch = false
        @Volatile var status = ""
        @Volatile var meldung: String? = null
        @Volatile var ordnerInfo: Map<String, Aufraeumen.Info>? = null
        @Volatile var detail: Aufraeumen.Detail? = null
        @Volatile var gruppen: List<Aufraeumen.Gruppe>? = null
        @Volatile var dateiGruppen: List<List<java.io.File>>? = null
        @Volatile var dateiNeu = false

        fun start(c: Context, work: (Context, (String) -> Unit) -> String) {
            job = work
            running = true
            abbruch = false
            meldung = null
            status = "Startet …"
            c.startForegroundService(Intent(c, AufraeumService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 1, Intent(this, AufraeumActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "aufraeumen").setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Duplikate aufräumen").setContentText(text).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel("aufraeumen", "Aufräumen", NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 29) startForeground(3, notification("Läuft"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(3, notification("Läuft"))
        val work = job
        job = null
        if (work == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "androidumzug:aufraeumen").apply { acquire(6 * 60 * 60 * 1000L) }
        val app = applicationContext
        Thread {
            meldung = try {
                work(app) {
                    status = it
                    manager.notify(3, notification(it))
                }
            } catch (e: Throwable) {
                "Abgebrochen: ${e.message ?: e.javaClass.simpleName}"
            }
            running = false
            if (wake.isHeld) wake.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }.start()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        abbruch = true
        stopSelf()
    }
}
