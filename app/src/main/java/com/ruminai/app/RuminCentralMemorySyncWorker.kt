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
        if (!RuminSupabaseMemoryBroker.isConfigured()) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "Supabase Memory URL/Publishable Key is not configured.")
            return Result.failure()
        }
        val token = try { RuminCentralSyncStore.loadSupabaseToken(applicationContext) } catch (_: Exception) { null }
        if (token.isNullOrBlank()) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "This device is not enrolled in Central Memory.")
            return Result.failure()
        }
        val snapshot = try { RuminCentralSyncStore.loadSnapshot(applicationContext) } catch (_: Exception) { null }
        if (snapshot.isNullOrBlank()) {
            RuminCentralSyncStore.markSyncFailed(applicationContext, "No local memory snapshot is available to sync.")
            return Result.failure()
        }
        RuminCentralSyncStore.markSyncStarted(applicationContext)
        return try {
            // Pull every device snapshot before uploading. The broker stores one file per
            // installation, so a stale device cannot overwrite another device's memory.
            val download = RuminSupabaseMemoryBroker.download(applicationContext, token)
            // Auth refresh rotates refresh tokens; use the new token returned by the read
            // when performing the following upsert in this same worker run.
            val activeToken = download.optString("syncToken").ifBlank { token }
            val activeAccessToken = download.optString("accessToken")
            var mergedSnapshot: String = snapshot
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
                throw IllegalStateException(download.optString("message").ifBlank { "Central Memory download failed." })
            }
            // Make conversations merged from other enrolled devices available in this
            // device's local archive and AI context as well as in the encrypted cloud snapshot.
            val mergedNative = org.json.JSONObject(mergedSnapshot).optJSONObject("native")
            val mergedChatHistory = mergedNative?.optString("chatHistory", "[]") ?: "[]"
            if (!RuminChatHistoryStore.importLegacy(applicationContext, mergedChatHistory)) {
                throw IllegalStateException("Merged Central Memory chat archive could not be imported locally.")
            }
            RuminCentralSyncStore.cacheSnapshot(applicationContext, mergedSnapshot)
            if (RuminCentralSyncStore.isSnapshotAlreadySynced(applicationContext, mergedSnapshot)) {
                RuminCentralSyncStore.markSnapshotAlreadySynced(applicationContext)
                return Result.success()
            }
            val encrypted = RuminCentralMemoryCrypto.encryptSnapshot(applicationContext, mergedSnapshot)
            val response = RuminSupabaseMemoryBroker.upload(applicationContext, activeToken, encrypted, activeAccessToken)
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
            RuminCentralSyncStore.markSynced(applicationContext, mergedSnapshot)
            Result.success()
        } catch (error: Exception) {
            val message = error.message ?: "Supabase Memory upload failed."
            if (message.contains("401") || message.contains("revoked", ignoreCase = true) ||
                message.contains("enrolled", ignoreCase = true) ||
                message.contains("refresh token", ignoreCase = true) ||
                message.contains("session not found", ignoreCase = true) ||
                message.contains("anonymous sign-ins are disabled", ignoreCase = true)) {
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
