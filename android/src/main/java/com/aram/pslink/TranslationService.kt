package com.aram.pslink

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

/** Keeps the process important while a model load, download, OCR, audio, or file translation is running. */
class TranslationService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Vellum Translate translation", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps local translation running while Vellum Translate is in the background."
                    setShowBadge(false)
                }
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Vellum Translate")
            .setContentText("تعمل الترجمة المحلية في الخلفية…")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "pslink_translation"
        const val NOTIFICATION_ID = 7041
    }
}
