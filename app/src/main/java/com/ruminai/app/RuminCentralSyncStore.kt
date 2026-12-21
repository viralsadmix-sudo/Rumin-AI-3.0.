package com.ruminai.app

import android.content.Context
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID

/** Device token and latest snapshot are encrypted with an Android Keystore AES-GCM key. */
internal object RuminCentralSyncStore {
    private const val PREFS = "rumin_central_sync_v1"
    private const val TOKEN = "sync_token"
    private const val DEVICE_ID = "device_id"
    private const val LAST_SYNC = "last_sync_at"
    private const val LAST_SYNC_HASH = "last_sync_hash"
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

    fun cacheSnapshot(context: Context, snapshot: String) {
        require(snapshot.length <= 8 * 1024 * 1024) { "Memory snapshot 8 MB-এর বেশি।" }
        val sealed = RuminCentralMemoryCrypto.sealLocal(context, snapshot.toByteArray(StandardCharsets.UTF_8), "snapshot")
        File(context.filesDir, SNAPSHOT_FILE).writeText(sealed, StandardCharsets.UTF_8)
    }

    fun loadSnapshot(context: Context): String? {
        val file = File(context.filesDir, SNAPSHOT_FILE)
        if (!file.isFile) return null
        return String(RuminCentralMemoryCrypto.openLocal(context, file.readText(StandardCharsets.UTF_8), "snapshot"), StandardCharsets.UTF_8)
    }

    fun isSnapshotAlreadySynced(context: Context, snapshot: String): Boolean {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(snapshot.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LAST_SYNC_HASH, "") == hash
    }

    fun markSynced(context: Context, snapshot: String, timestamp: Long = System.currentTimeMillis()) {
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(snapshot.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(LAST_SYNC, timestamp).putString(LAST_SYNC_HASH, hash).apply()
    }

    fun lastSyncedAt(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(LAST_SYNC, 0L)

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(TOKEN).remove(DEVICE_ID).remove(LAST_SYNC).remove(LAST_SYNC_HASH).commit()
        File(context.filesDir, SNAPSHOT_FILE).delete()
    }
}
