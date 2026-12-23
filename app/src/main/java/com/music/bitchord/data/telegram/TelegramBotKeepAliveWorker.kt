package com.music.bitchord.data.telegram

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.music.bitchord.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Watchdog and keep-alive worker ensuring the Pusic Telegram Bot remains responsive
 * even when the phone goes idle / enters Doze, the app is swiped away from Recents,
 * the device reboots, or the network switches.
 */
class TelegramBotKeepAliveWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        TelegramBotStore.init(applicationContext)
        if (!TelegramBotStore.hasMainBotToken() || !TelegramBotStore.botAssistantEnabled.value) {
            TelegramBotWatchdogReceiver.cancel(applicationContext)
            return Result.success()
        }

        val token = TelegramBotStore.effectiveBotToken()
        if (token.isBlank()) {
            return Result.success()
        }

        // Try starting or reviving the persistent ForegroundService + polling loop
        TelegramBotForegroundService.start(applicationContext)
        TelegramInteractiveBot.ensureAlive(applicationContext)
        TelegramBotWatchdogReceiver.scheduleNext(applicationContext)

        // Only run a bounded poll window if the primary polling loop is not actively running
        if (!TelegramInteractiveBot.isLoopActive()) {
            runCatching { setForeground(createWorkerForegroundInfo()) }
            TelegramInteractiveBot.pollSessionWindow(applicationContext, durationMs = 20_000L)
        }

        return Result.success()
    }

    private fun createWorkerForegroundInfo(): ForegroundInfo {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        applicationContext.getString(R.string.telegram_bot_service_title),
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply { setShowBadge(false) },
                )
            }
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(applicationContext.getString(R.string.telegram_bot_service_title))
            .setContentText("Syncing Telegram bot…")
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(WORKER_NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(WORKER_NOTIF_ID, notification)
        }
    }

    companion object {
        private const val TAG = "TelegramBotKeepAlive"
        private const val CHANNEL_ID = "pusic_telegram_bot"
        private const val WORKER_NOTIF_ID = 93043
        private const val PERIODIC_WORK_NAME = "pusic_telegram_bot_keep_alive"
        private const val ONESHOT_WORK_NAME = "pusic_telegram_bot_watchdog"

        fun schedulePeriodic(context: Context) {
            if (!TelegramBotStore.hasMainBotToken() || !TelegramBotStore.botAssistantEnabled.value) return
            TelegramBotWatchdogReceiver.scheduleNext(context)
            try {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

                val request = PeriodicWorkRequestBuilder<TelegramBotKeepAliveWorker>(
                    15, TimeUnit.MINUTES,
                    5, TimeUnit.MINUTES,
                )
                    .setConstraints(constraints)
                    .build()

                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request,
                )
                Log.d(TAG, "Periodic keepalive watchdog scheduled (15 min interval + 2 min alarm pulse).")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to schedule periodic keepalive: ${e.message}")
            }
        }

        fun triggerImmediate(context: Context) {
            if (!TelegramBotStore.hasMainBotToken() || !TelegramBotStore.botAssistantEnabled.value) return
            try {
                val request = OneTimeWorkRequestBuilder<TelegramBotKeepAliveWorker>()
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    )
                    .build()

                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    ONESHOT_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request,
                )
                Log.d(TAG, "Immediate keepalive watchdog triggered.")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to trigger immediate keepalive: ${e.message}")
            }
        }

        fun cancel(context: Context) {
            TelegramBotWatchdogReceiver.cancel(context)
            try {
                val wm = WorkManager.getInstance(context.applicationContext)
                wm.cancelUniqueWork(PERIODIC_WORK_NAME)
                wm.cancelUniqueWork(ONESHOT_WORK_NAME)
            } catch (_: Exception) {}
        }
    }
}

/**
 * Lightweight Doze-friendly AlarmManager pulse every 2 minutes so the Telegram bot
 * stays connected and recovers instantly if Android pauses sockets during idle periods.
 */
class TelegramBotWatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        TelegramBotStore.init(appContext)
        if (!TelegramBotStore.hasMainBotToken() || !TelegramBotStore.botAssistantEnabled.value) {
            cancel(appContext)
            return
        }

        // Schedule the next pulse right away
        scheduleNext(appContext)

        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                TelegramBotForegroundService.start(appContext)
                TelegramInteractiveBot.ensureAlive(appContext)
                if (!TelegramInteractiveBot.isLoopActive()) {
                    TelegramInteractiveBot.pollSessionWindow(appContext, durationMs = 7_500L)
                }
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    companion object {
        private const val REQUEST_CODE = 93044
        private const val PULSE_INTERVAL_MS = 120_000L // 2 minutes
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private fun pendingIntent(context: Context): PendingIntent {
            val intent = Intent(context.applicationContext, TelegramBotWatchdogReceiver::class.java)
            return PendingIntent.getBroadcast(
                context.applicationContext,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        fun scheduleNext(context: Context, delayMs: Long = PULSE_INTERVAL_MS) {
            if (!TelegramBotStore.hasMainBotToken() || !TelegramBotStore.botAssistantEnabled.value) return
            runCatching {
                val am = context.applicationContext.getSystemService(AlarmManager::class.java) ?: return
                val triggerAt = System.currentTimeMillis() + delayMs
                val pi = pendingIntent(context)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                }
            }
        }

        fun cancel(context: Context) {
            runCatching {
                val am = context.applicationContext.getSystemService(AlarmManager::class.java) ?: return
                am.cancel(pendingIntent(context))
            }
        }
    }
}

/**
 * Receiver waking up the Telegram Bot foreground service and keep-alive watchdog upon
 * device boot or app update.
 */
class TelegramBotBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            TelegramBotStore.init(context)
            if (TelegramBotStore.hasMainBotToken() && TelegramBotStore.botAssistantEnabled.value) {
                Log.d("TelegramBotBootReceiver", "Boot or update detected ($action). Restoring Telegram Bot...")
                TelegramBotKeepAliveWorker.triggerImmediate(context)
                TelegramBotKeepAliveWorker.schedulePeriodic(context)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    TelegramBotForegroundService.start(context)
                }
            }
        }
    }
}
