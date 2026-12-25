package com.ruminai.app

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import android.system.Os
import java.nio.charset.StandardCharsets
import java.util.UUID

/** Device token and latest snapshot are encrypted with an Android Keystore AES-GCM key. */
internal object RuminCentralSyncStore {
    private const val PREFS = "rumin_central_sync_v1"
    private const val TOKEN = "sync_token"
    private const val SUPABASE_TOKEN = "supabase_refresh_token"
    private const val DEVICE_ID = "device_id"
    private const val LAST_SYNC = "last_sync_at"
    private const val LAST_SYNC_HASH = "last_sync_hash"
    private const val SYNC_STATUS = "sync_status"
    private const val SYNC_ERROR = "sync_error"
    private const val SNAPSHOT_FILE = "rumin-central-memory.snapshot.enc"

    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(DEVICE_ID, null)?.let { return it }
        val value = UUID.randomUUID().toString()
        prefs.edit().putString(DEVICE_ID, value).commit()
        return value
    }

    fun saveToken(context: Context, token: String) {
        require(token.length >= 32)
        val sealed = RuminCentralMemoryCrypto.sealLocal(context, token.toByteArray(StandardCharsets.UTF_8), "sync-token")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(TOKEN, sealed).commit()
    }

    fun loadToken(context: Context): String? {
        val sealed = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TOKEN, null) ?: return null
        return String(RuminCentralMemoryCrypto.openLocal(context, sealed, "sync-token"), StandardCharsets.UTF_8)
    }

    fun hasToken(context: Context): Boolean = !loadToken(context).isNullOrBlank()

    /** Supabase refresh token uses a separate slot so legacy Drive broker tokens cannot be mistaken for Auth refresh tokens. */
    fun saveSupabaseToken(context: Context, token: String) {
        // Supabase refresh tokens are opaque: do not impose a local minimum length
        // that the Auth provider does not guarantee. Validate presence only.
        require(token.isNotBlank()) { "Supabase Auth refresh token খালি এসেছে; session সংরক্ষণ করা যায়নি।" }
        val sealed = RuminCentralMemoryCrypto.sealLocal(
            context, token.toByteArray(StandardCharsets.UTF_8), "supabase-refresh-token"
        )
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(SUPABASE_TOKEN, sealed).commit()
        check(saved) { "Supabase refresh token Android-এর encrypted storage-এ সংরক্ষণ করা যায়নি।" }
    }

    fun loadSupabaseToken(context: Context): String? {
        val sealed = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(SUPABASE_TOKEN, null) ?: return null
        return String(
            RuminCentralMemoryCrypto.openLocal(context, sealed, "supabase-refresh-token"),
            StandardCharsets.UTF_8
        )
    }

    fun hasSupabaseToken(context: Context): Boolean =
        !loadSupabaseToken(context).isNullOrBlank()

    fun clearSupabaseToken(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(SUPABASE_TOKEN).commit()
    }

    fun cacheSnapshot(context: Context, snapshot: String) {
        require(snapshot.toByteArray(StandardCharsets.UTF_8).size <= 8 * 1024 * 1024) { "Memory snapshot 8 MB-এর বেশি।" }
        val sealed = RuminCentralMemoryCrypto.sealLocal(context, snapshot.toByteArray(StandardCharsets.UTF_8), "snapshot")
        val target = File(context.filesDir, SNAPSHOT_FILE)
        val temporary = File(context.filesDir, "$SNAPSHOT_FILE.tmp")
        try {
            FileOutputStream(temporary, false).use { output ->
                output.write(sealed.toByteArray(StandardCharsets.UTF_8))
                output.fd.sync()
            }
            // POSIX rename in the same app-private directory atomically replaces the old
            // snapshot, so a process death cannot leave a partially written cache.
            Os.rename(temporary.absolutePath, target.absolutePath)
        } catch (error: Exception) {
            temporary.delete()
            throw IllegalStateException("Central Memory local snapshot could not be committed safely.", error)
        }
        val hash = snapshotHash(snapshot)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(LAST_SYNC_HASH, "") != hash) {
            prefs.edit().putString(SYNC_STATUS, "pending").remove(SYNC_ERROR).apply()
        }
    }

    fun loadSnapshot(context: Context): String? {
        val file = File(context.filesDir, SNAPSHOT_FILE)
        if (!file.isFile) return null
        return String(RuminCentralMemoryCrypto.openLocal(context, file.readText(StandardCharsets.UTF_8), "snapshot"), StandardCharsets.UTF_8)
    }

    private fun snapshotHash(snapshot: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(snapshot.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun isSnapshotAlreadySynced(context: Context, snapshot: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(LAST_SYNC_HASH, "") == snapshotHash(snapshot)

    fun markSyncStarted(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(SYNC_STATUS, "syncing").remove(SYNC_ERROR).apply()
    }

    fun markSyncRetrying(context: Context, message: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(SYNC_STATUS, "retrying")
            .putString(SYNC_ERROR, message.take(240)).apply()
    }

    fun markSyncFailed(context: Context, message: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(SYNC_STATUS, "failed")
            .putString(SYNC_ERROR, message.take(240)).apply()
    }

    fun syncStatus(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(SYNC_STATUS, "idle") ?: "idle"

    fun lastSyncError(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(SYNC_ERROR, "").orEmpty()

    fun markSnapshotAlreadySynced(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(SYNC_STATUS, "synced").remove(SYNC_ERROR).apply()
    }

    fun markSynced(context: Context, snapshot: String, timestamp: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(LAST_SYNC, timestamp)
            .putString(LAST_SYNC_HASH, snapshotHash(snapshot))
            .putString(SYNC_STATUS, "synced")
            .remove(SYNC_ERROR)
            .apply()
    }

    fun lastSyncedAt(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_SYNC, 0L)

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(TOKEN).remove(SUPABASE_TOKEN).remove(DEVICE_ID).remove(LAST_SYNC).remove(LAST_SYNC_HASH)
            .remove(SYNC_STATUS).remove(SYNC_ERROR).commit()
        File(context.filesDir, SNAPSHOT_FILE).delete()
    }
}
