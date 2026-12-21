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
        if (!RuminCentralMemoryBroker.isConfigured()) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "Central Drive Broker URL is not configured.")
            return Result.failure()
        }
        val token = try { RuminCentralSyncStore.loadToken(applicationContext) } catch (_: Exception) { null }
        if (token.isNullOrBlank()) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "This device is not enrolled in Central Memory.")
            return Result.failure()
        }
        val snapshot = try { RuminCentralSyncStore.loadSnapshot(applicationContext) } catch (_: Exception) { null }
        if (snapshot.isNullOrBlank()) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "No local memory snapshot is available to sync.")
            return Result.failure()
        }
        if (RuminCentralSyncStore.isSnapshotAlreadySynced(applicationContext, snapshot)) {
            // Clear stale pending/retry UI state without changing the last network upload timestamp.
            RuminCentralSyncStore.markSnapshotAlreadySynced(applicationContext)
            return Result.success()
        }
        RuminCentralSyncStore.markSyncStarted(applicationContext)
        return try {
            val encrypted = RuminCentralMemoryCrypto.encryptSnapshot(applicationContext, snapshot)
            val response = RuminCentralMemoryBroker.upload(token, encrypted)
            if (!response.optBoolean("ok")) {
                val code = response.optString("code")
                val message = response.optString("message").ifBlank { "Central Memory upload was rejected." }
                if (code in setOf("AUTH_REQUIRED", "TOKEN_INVALID", "TOKEN_REVOKED")) {
                    RuminCentralSyncStore.markSyncFailed(applicationContext, message)
                    return Result.failure()
                }
                RuminCentralSyncStore.markSyncRetrying(applicationContext, message)
                return Result.retry()
            }
            RuminCentralSyncStore.markSynced(applicationContext, snapshot)
            Result.success()
        } catch (error: Exception) {
            val message = error.message ?: "Central Memory upload failed."
            if (message.contains("401") || message.contains("revoked", ignoreCase = true) ||
                message.contains("enrolled", ignoreCase = true)) {
                RuminCentralSyncStore.markSyncFailed(applicationContext, message)
                Result.failure()
            } else {
                RuminCentralSyncStore.markSyncRetrying(applicationContext, message)
                Result.retry()
            }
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
