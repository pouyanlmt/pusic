package com.music.bitchord.data.telegram

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.music.bitchord.MainActivity
import com.music.bitchord.R

/**
 * Foreground service keeping [TelegramInteractiveBot] alive when the user wants
 * full interactive Pusic account & playback access directly from Telegram.
 */
class TelegramBotForegroundService : android.app.Service() {

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    @Volatile
    private var stoppedByUser = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TelegramBotStore.init(applicationContext)
        if (intent?.action == ACTION_STOP_BOT) {
            stoppedByUser = true
            TelegramBotStore.setBotAssistantEnabled(false)
            TelegramBotKeepAliveWorker.cancel(applicationContext)
            TelegramInteractiveBot.stop()
            releaseLocks()
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }

        if (!TelegramBotStore.hasMainBotToken() || !TelegramBotStore.botAssistantEnabled.value) {
            TelegramInteractiveBot.stop()
            releaseLocks()
            runCatching { stopSelf() }
            return START_NOT_STICKY
        }

        stoppedByUser = false
        ensureNotificationChannel()
        val notification = buildNotification()
        val promoted = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: Throwable) {
            false
        }
        if (!promoted) {
            releaseLocks()
            runCatching { stopSelf() }
            TelegramInteractiveBot.ensureAlive(applicationContext)
            return START_NOT_STICKY
        }

        acquireLocks()
        registerNetworkCallback()
        TelegramBotKeepAliveWorker.schedulePeriodic(applicationContext)
        TelegramInteractiveBot.ensureAlive(applicationContext)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (!stoppedByUser && TelegramBotStore.hasMainBotToken() && TelegramBotStore.botAssistantEnabled.value) {
            TelegramBotKeepAliveWorker.triggerImmediate(applicationContext)
            TelegramBotKeepAliveWorker.schedulePeriodic(applicationContext)
            TelegramBotWatchdogReceiver.scheduleNext(applicationContext, 1_500L)
        }
    }

    override fun onDestroy() {
        unregisterNetworkCallback()
        releaseLocks()
        if (stoppedByUser || !TelegramBotStore.botAssistantEnabled.value || !TelegramBotStore.hasMainBotToken()) {
            TelegramInteractiveBot.stop()
        } else {
            // System killed/recycled the foreground service while user still wants bot active;
            // schedule immediate recovery instead of leaving the bot disconnected.
            TelegramBotWatchdogReceiver.scheduleNext(applicationContext, 1_500L)
            TelegramBotKeepAliveWorker.triggerImmediate(applicationContext)
        }
        super.onDestroy()
    }

    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BitChord:TelegramBotWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire()
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                @Suppress("DEPRECATION")
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "BitChord:TelegramBotWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }

    @Volatile
    private var activeNetworkHandle: Long? = null

    @Volatile
    private var networkWasLost: Boolean = false

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        activeNetworkHandle = cm.activeNetwork?.networkHandle
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val handle = network.networkHandle
                val previous = activeNetworkHandle
                val shouldReconnect = networkWasLost || (previous != null && previous != handle)
                activeNetworkHandle = handle
                networkWasLost = false
                if (shouldReconnect && TelegramBotStore.hasMainBotToken() && TelegramBotStore.botAssistantEnabled.value) {
                    TelegramInteractiveBot.reconnect(applicationContext, resetConnections = true)
                }
            }

            override fun onLost(network: Network) {
                if (activeNetworkHandle == network.networkHandle) {
                    networkWasLost = true
                    activeNetworkHandle = null
                }
            }
        }
        networkCallback = cb
        runCatching { cm.registerNetworkCallback(request, cb) }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        activeNetworkHandle = null
        networkWasLost = false
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = android.app.NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.telegram_bot_service_title),
                    android.app.NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = getString(R.string.telegram_bot_service_subtitle)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): android.app.Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = android.app.PendingIntent.getActivity(
            this,
            0,
            openIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, TelegramBotForegroundService::class.java).apply {
            action = ACTION_STOP_BOT
        }
        val stopPending = android.app.PendingIntent.getService(
            this,
            1,
            stopIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )

        val botName = TelegramBotStore.botUsername.value
            .takeIf { it.isNotBlank() }
            ?.let { "@$it" }
            ?: "Pusic Bot"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(getString(R.string.telegram_bot_service_title))
            .setContentText("$botName • ${getString(R.string.telegram_bot_service_subtitle)}")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.telegram_bot_service_stop), stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "pusic_telegram_bot"
        private const val NOTIFICATION_ID = 93041
        private const val ACTION_STOP_BOT = "com.music.bitchord.telegram.ACTION_STOP_BOT"

        private fun canPromoteForegroundService(): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            val info = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(info)
            return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
        }

        fun start(context: Context) {
            if (!TelegramBotStore.hasMainBotToken()) return
            val appContext = context.applicationContext
            TelegramBotKeepAliveWorker.schedulePeriodic(appContext)
            TelegramInteractiveBot.ensureAlive(appContext)
            if (!canPromoteForegroundService()) return
            try {
                val intent = Intent(appContext, TelegramBotForegroundService::class.java)
                ContextCompat.startForegroundService(appContext, intent)
            } catch (_: Throwable) {
                // Fall back to in-process polling if background FGS launch is restricted on OS 12+
                TelegramInteractiveBot.ensureAlive(appContext)
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            TelegramBotKeepAliveWorker.cancel(appContext)
            TelegramInteractiveBot.stop()
            runCatching {
                appContext.stopService(
                    Intent(appContext, TelegramBotForegroundService::class.java),
                )
            }
        }
    }
}
