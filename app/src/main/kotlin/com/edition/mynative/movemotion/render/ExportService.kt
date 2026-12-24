package com.edition.mynative.movemotion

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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Mantém o app vivo enquanto exporta em segundo plano e mostra o andamento na notificação. */
class ExportService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = note(this, 0, "Preparando…")
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(1, n)
        if (!running) stopSelf()
        return START_NOT_STICKY
    }

    companion object {
        @Volatile
        private var running = false

        private fun manager(c: Context): NotificationManager {
            val m = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) {
                m.createNotificationChannel(NotificationChannel("export", "Exportação", NotificationManager.IMPORTANCE_LOW))
                m.createNotificationChannel(NotificationChannel("done", "Exportação pronta", NotificationManager.IMPORTANCE_DEFAULT))
            }
            return m
        }

        private fun note(c: Context, pct: Int, text: String): Notification {
            manager(c)
            return NotificationCompat.Builder(c, "export")
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("Exportando $pct%")
                .setContentText(text)
                .setProgress(100, pct, false)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build()
        }

        fun start(c: Context) {
            running = true
            runCatching { ContextCompat.startForegroundService(c, Intent(c, ExportService::class.java)) }
        }

        fun progress(c: Context, pct: Int, text: String) {
            if (running) manager(c).notify(1, note(c, pct, text))
        }

        fun stop(c: Context) {
            running = false
            // pequena espera: o serviço precisa ter chamado startForeground antes de parar
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (!running) {
                    c.stopService(Intent(c, ExportService::class.java))
                    manager(c).cancel(1)
                }
            }, 800)
        }

        fun done(c: Context, ok: Boolean, time: String, png: Boolean) {
            val b = NotificationCompat.Builder(c, "done")
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle(if (ok) "Exportação pronta" else "A exportação falhou")
                .setContentText("Tempo: $time")
                .setAutoCancel(true)
            val uri = Mp4Exporter.lastUri
            if (ok && uri != null) {
                val open = Intent(Intent.ACTION_VIEW).setDataAndType(uri, if (png) "image/png" else "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                b.setContentIntent(PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            manager(c).notify(2, b.build())
        }
    }
}
