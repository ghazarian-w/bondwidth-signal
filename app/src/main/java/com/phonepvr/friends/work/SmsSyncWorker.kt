package com.phonepvr.friends.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.phonepvr.friends.data.repository.SmsAutoSync
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

private const val UNIQUE_WORK_NAME = "friends-sms-sync"

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SmsSyncWorkerEntryPoint {
    fun smsAutoSync(): SmsAutoSync
}

/**
 * Backstop for [SmsAutoSync]: even when the process is never resumed (so
 * neither the live ContentObserver nor the process-lifecycle resume hook
 * fire), this periodic worker drags new incoming texts into the timeline.
 * Safe no-op while the SMS tracking toggle is off or READ_SMS is missing;
 * idempotent via the timeline `callDedupKey` UNIQUE.
 */
class SmsSyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(
            applicationContext,
            SmsSyncWorkerEntryPoint::class.java,
        )
        runCatching { deps.smsAutoSync().syncAllPeople() }
        return Result.success()
    }
}

/** Schedules the periodic SMS sync, keeping any existing schedule. */
fun scheduleSmsSyncWork(context: Context) {
    val request = PeriodicWorkRequestBuilder<SmsSyncWorker>(6, TimeUnit.HOURS).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        UNIQUE_WORK_NAME,
        ExistingPeriodicWorkPolicy.KEEP,
        request,
    )
}
