package com.example.migratable.emailrelay

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** 后台轮询调度：根据配置开启/取消 WorkManager 周期任务 */
object RelayPollScheduler {
    private const val WORK_NAME = "email_relay_poll"
    private const val MIN_INTERVAL_MIN = 15L // WorkManager 周期下限

    fun sync(context: Context) {
        RelayConfig.init(context)
        if (RelayConfig.autoPoll && RelayConfig.isReady()) {
            val interval = RelayConfig.pollMinutes.toLong().coerceAtLeast(MIN_INTERVAL_MIN)
            val request = PeriodicWorkRequestBuilder<RelayPollWorker>(interval, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )
        } else {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        }
    }
}
