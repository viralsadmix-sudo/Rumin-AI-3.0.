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
    override suspend fun doWork(): Result = synchronized(SYNC_LOCK) {
        performSync()
    }

    private fun performSync(): Result {
        if (!RuminCentralMemoryBroker.isConfigured()) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "Central Drive Broker URL is not configured.")
            return Result.failure()
        }
        val token = try { RuminCentralSyncStore.loadToken(applicationContext) } catch (_: Exception) { null }
        val syncToken = token?.takeIf { it.isNotBlank() }
        if (syncToken == null) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "This device is not enrolled in Central Memory.")
            return Result.failure()
        }
        val snapshot = try { RuminCentralSyncStore.loadSnapshot(applicationContext) } catch (_: Exception) { null }
        val localSnapshot = snapshot?.takeIf { it.isNotBlank() }
        if (localSnapshot == null) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "No local memory snapshot is available to sync.")
            return Result.failure()
        }
        RuminCentralSyncStore.markSyncStarted(applicationContext)
        return try {
            // Pull every per-device archive before upload so one phone cannot overwrite another phone's newer memory.
            val download = RuminCentralMemoryBroker.download(syncToken)
            var mergedSnapshot: String = localSnapshot
            if (download.optBoolean("ok")) {
                val envelopes = download.optJSONArray("envelopes")
                if (envelopes != null) {
                    for (index in 0 until envelopes.length()) {
                        val envelope = envelopes.optJSONObject(index) ?: continue
                        val remote = RuminCentralMemoryCrypto.decryptSnapshotWithLocalKey(applicationContext, envelope)
                        mergedSnapshot = RuminCentralMemorySnapshotMerger.merge(mergedSnapshot, remote)
                    }
                } else {
                    val legacy = download.optJSONObject("envelope")
                    if (legacy != null) {
                        val remote = RuminCentralMemoryCrypto.decryptSnapshotWithLocalKey(applicationContext, legacy)
                        mergedSnapshot = RuminCentralMemorySnapshotMerger.merge(mergedSnapshot, remote)
                    }
                }
            } else if (download.optString("code") != "MEMORY_NOT_FOUND") {
                throw IllegalStateException(download.optString("message").ifBlank { "Central Drive download failed." })
            }

            // Restore merged remote/local data into native stores before acknowledging sync.
            if (!RuminCentralMemorySnapshotRestorer.restore(applicationContext, mergedSnapshot)) {
                throw IllegalStateException("Merged Central Drive Memory could not be restored into local Rumin stores.")
            }
            RuminCentralSyncStore.cacheSnapshot(applicationContext, mergedSnapshot)
            if (RuminCentralSyncStore.isSnapshotAlreadySynced(applicationContext, mergedSnapshot)) {
                RuminCentralSyncStore.markSnapshotAlreadySynced(applicationContext)
                return Result.success()
            }

            val encrypted = RuminCentralMemoryCrypto.encryptSnapshot(applicationContext, mergedSnapshot)
            val response = RuminCentralMemoryBroker.upload(syncToken, encrypted)
            if (!response.optBoolean("ok")) {
                val code = response.optString("code")
                val message = response.optString("message").ifBlank { "Central Drive upload was rejected." }
                if (code in setOf("AUTH_REQUIRED", "TOKEN_INVALID", "TOKEN_REVOKED")) {
                    RuminCentralSyncStore.markSyncFailed(applicationContext, message)
                    return Result.failure()
                }
                RuminCentralSyncStore.markSyncRetrying(applicationContext, message)
                return Result.retry()
            }
            RuminCentralSyncStore.markSynced(applicationContext, mergedSnapshot)
            Result.success()
        } catch (error: Exception) {
            val message = error.message ?: "Central Drive Memory sync failed."
            if (message.contains("401") || message.contains("revoked", ignoreCase = true) ||
                message.contains("enrolled", ignoreCase = true) ||
                message.contains("TOKEN_INVALID") || message.contains("TOKEN_REVOKED") ||
                message.contains("AUTH_REQUIRED")) {
                RuminCentralSyncStore.markSyncFailed(applicationContext, message)
                Result.failure()
            } else {
                RuminCentralSyncStore.markSyncRetrying(applicationContext, message)
                Result.retry()
            }
        }
    }

    private companion object {
        val SYNC_LOCK = Any()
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
