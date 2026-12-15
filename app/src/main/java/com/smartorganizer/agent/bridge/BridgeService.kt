package com.smartorganizer.agent.bridge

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
import androidx.lifecycle.lifecycleScope
import com.smartorganizer.agent.MainActivity
import com.smartorganizer.agent.R
import com.smartorganizer.agent.SmartOrganizerApp
import com.smartorganizer.agent.runtime.OrganizerRuntime
import kotlinx.coroutines.launch

class BridgeService : LifecycleService() {
    private val runtime: OrganizerRuntime
        get() = (application as SmartOrganizerApp).runtime

    private var server: OrganizerBridgeServer? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        promoteToForeground(getString(R.string.bridge_notification_starting))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopServer()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        lifecycleScope.launch {
            val config = runtime.awaitHttpBridgeConfig()
            if (!config.enabled || config.token.isBlank()) {
                stopServer()
                ServiceCompat.stopForeground(this@BridgeService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }
            startServer(config)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    private fun startServer(config: HttpBridgeConfig) {
        stopServer()
        val next = OrganizerBridgeServer(runtime, config)
        try {
            next.start()
            server = next
            val where = if (config.allowLan) {
                lanIpv4Address()?.let { "$it:${config.port}" } ?: next.listeningOn
            } else {
                "${HttpBridgeConfig.LOOPBACK_HOST}:${config.port}"
            }
            promoteToForeground(getString(R.string.bridge_notification_text, where))
            runtime.markHttpBridgeListening(where)
        } catch (error: Exception) {
            next.stop()
            runtime.recordFailure("HTTP bridge could not listen on port ${config.port}", error)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopServer() {
        server?.stop()
        server = null
        runtime.markHttpBridgeListening(null)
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

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bridge_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun notification(text: String): Notification {
        val launch = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.bridge_notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(launch)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "organizer-http-bridge"
        private const val NOTIFICATION_ID = 32
        private const val ACTION_STOP = "com.smartorganizer.agent.STOP_HTTP_BRIDGE"

        fun start(context: Context) {
            val intent = Intent(context, BridgeService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, BridgeService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
