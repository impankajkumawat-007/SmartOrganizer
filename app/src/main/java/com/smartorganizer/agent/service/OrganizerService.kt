package com.smartorganizer.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import com.smartorganizer.agent.MainActivity
import com.smartorganizer.agent.R
import com.smartorganizer.agent.SmartOrganizerApp
import com.smartorganizer.agent.runtime.OrganizerRuntime

class OrganizerService : LifecycleService() {
    private val runtime: OrganizerRuntime
        get() = (application as SmartOrganizerApp).runtime

    private var watchGeneration = 0

    override fun onCreate() {
        super.onCreate()
        createChannel()
        promoteToForeground("Watching the inbox. New files are sorted offline.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            runtime.stopWatchLoop(watchGeneration)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        promoteToForeground("Checking the inbox for new files.")
        watchGeneration = runtime.ensureWatchLoop()
        runtime.setWatchingFromService(true)
        runtime.ensureEngineLoaded()
        return START_STICKY
    }

    override fun onDestroy() {
        runtime.stopWatchLoop(watchGeneration)
        super.onDestroy()
    }

    private fun promoteToForeground(text: String) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(text),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.watch_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun notification(text: String): Notification {
        val launch = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.watch_notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(launch)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "organizer-watch"
        private const val NOTIFICATION_ID = 31
        private const val ACTION_STOP = "com.smartorganizer.agent.STOP_WATCH"

        fun start(context: Context) {
            val intent = Intent(context, OrganizerService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, OrganizerService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
