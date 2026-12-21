package com.ruminai.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

internal class RuminCentralMemorySyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!RuminCentralMemoryBroker.isConfigured()) return Result.failure()
        val token = try { RuminCentralSyncStore.loadToken(applicationContext) } catch (_: Exception) { null }
            ?: return Result.failure()
        val snapshot = try { RuminCentralSyncStore.loadSnapshot(applicationContext) } catch (_: Exception) { null }
            ?: return Result.retry()
        if (RuminCentralSyncStore.isSnapshotAlreadySynced(applicationContext, snapshot)) return Result.success()
        return try {
            val encrypted = RuminCentralMemoryCrypto.encryptSnapshot(applicationContext, snapshot)
            val result = RuminCentralMemoryBroker.upload(token, encrypted)
            if (!result.optBoolean("ok")) return Result.retry()
            RuminCentralSyncStore.markSynced(applicationContext, snapshot)
            Result.success()
        } catch (error: Exception) {
            val message = error.message.orEmpty()
            if (message.contains("401") || message.contains("revoked", ignoreCase = true) ||
                message.contains("enrolled", ignoreCase = true)) Result.failure() else Result.retry()
        }
    }
}

internal object RuminCentralMemorySyncScheduler {
    private const val PERIODIC_NAME = "rumin-central-memory-periodic"
    private const val IMMEDIATE_NAME = "rumin-central-memory-immediate"

    private fun constraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<RuminCentralMemorySyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints())
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    fun syncNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<RuminCentralMemorySyncWorker>()
            .setConstraints(constraints())
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
        WorkManager.getInstance(context).cancelUniqueWork(IMMEDIATE_NAME)
    }
}
