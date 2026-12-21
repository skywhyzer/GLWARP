package com.glwarp.app.vpn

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
import com.glwarp.app.MainActivity
import com.glwarp.app.R

class GlwarpTunnelService : Service() {

    private val notificationManager: NotificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                isServiceRunning = true
                ensureNotificationChannel()
                val title = intent.getStringExtra(EXTRA_TITLE) ?: DEFAULT_TITLE
                val subtitle = intent.getStringExtra(EXTRA_SUBTITLE) ?: DEFAULT_SUBTITLE
                val notification = buildNotification(this, title, subtitle)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }

            ACTION_UPDATE -> {
                ensureNotificationChannel()
                val title = intent.getStringExtra(EXTRA_TITLE) ?: DEFAULT_TITLE
                val subtitle = intent.getStringExtra(EXTRA_SUBTITLE) ?: DEFAULT_SUBTITLE
                notificationManager.notify(NOTIFICATION_ID, buildNotification(this, title, subtitle))
            }

            ACTION_DISCONNECT -> {
                GlwarpVpnManager.getInstance(applicationContext).disconnectAsync()
            }

            ACTION_STOP -> {
                isServiceRunning = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isServiceRunning = false
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "glwarp_vpn"
        const val CHANNEL_NAME = "GLWARP VPN"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.glwarp.app.vpn.ACTION_START"
        const val ACTION_UPDATE = "com.glwarp.app.vpn.ACTION_UPDATE"
        const val ACTION_DISCONNECT = "com.glwarp.app.vpn.ACTION_DISCONNECT"
        const val ACTION_STOP = "com.glwarp.app.vpn.ACTION_STOP"

        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"

        private const val DEFAULT_TITLE = "GLWARP VPN"
        private const val DEFAULT_SUBTITLE = "Подключение..."

        @Volatile
        private var isServiceRunning = false

        fun updateNotificationIfRunning(context: Context, title: String, subtitle: String) {
            if (!isServiceRunning) return
            val appCtx = context.applicationContext
            val manager = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            manager.notify(NOTIFICATION_ID, buildNotification(appCtx, title, subtitle))
        }

        private fun buildNotification(context: Context, title: String, subtitle: String): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentPendingIntent = PendingIntent.getActivity(
                context,
                0,
                openIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val disconnectIntent = Intent(context, GlwarpTunnelService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            val disconnectPendingIntent = PendingIntent.getService(
                context,
                1,
                disconnectIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_glwarp)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentPendingIntent)
                .addAction(0, "Отключить", disconnectPendingIntent)
                .build()
        }
    }
}
