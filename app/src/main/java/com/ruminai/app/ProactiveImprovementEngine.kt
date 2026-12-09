package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A diagnosed capability gap. Diagnosis must come from a concrete native/provider signal. */
enum class ImprovementBlocker(val wireValue: String) {
    MISSING_PERMISSION("missing_permission"),
    OS_RESTRICTION("os_restriction"),
    UNSUPPORTED_API("unsupported_api"),
    MISSING_CAPABILITY("missing_capability"),
    PROVIDER_UNAVAILABLE("provider_unavailable"),
    NETWORK_UNAVAILABLE("network_unavailable"),
    APP_STATE_MISMATCH("app_state_mismatch"),
    VERIFICATION_FAILED("verification_failed"),
    UNKNOWN("unknown");

    companion object {
        fun from(value: String): ImprovementBlocker =
            entries.firstOrNull { it.wireValue == value.trim().lowercase() } ?: UNKNOWN
    }
}

enum class ImprovementPriority(val wireValue: String) {
    LOW("low"), NORMAL("normal"), HIGH("high"), CRITICAL("critical");
    companion object {
        fun from(value: String): ImprovementPriority =
            entries.firstOrNull { it.wireValue == value.trim().lowercase() } ?: NORMAL
    }
}

enum class ImprovementStatus(val wireValue: String) {
    PENDING("pending"), IN_PROGRESS("in_progress"), VERIFIED_COMPLETE("verified_complete"), BLOCKED("blocked");
    companion object {
        fun from(value: String): ImprovementStatus? =
            entries.firstOrNull { it.wireValue == value.trim().lowercase() }
    }
}

data class ImprovementTask(
    val id: String,
    val goal: String,
    val blocker: ImprovementBlocker,
    val reason: String,
    val recommendation: String,
    val priority: ImprovementPriority,
    val status: ImprovementStatus,
    val evidence: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastRemindedAt: Long
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("goal", goal).put("blocker", blocker.wireValue)
        .put("reason", reason).put("recommendation", recommendation)
        .put("priority", priority.wireValue).put("status", status.wireValue)
        .put("evidence", evidence).put("createdAt", createdAt)
        .put("updatedAt", updatedAt).put("lastRemindedAt", lastRemindedAt)

    companion object {
        fun fromJson(json: JSONObject): ImprovementTask? {
            val id = json.optString("id")
            val goal = json.optString("goal")
            val created = json.optLong("createdAt")
            if (id.isBlank() || goal.isBlank() || created <= 0L) return null
            return ImprovementTask(
                id = id,
                goal = goal,
                blocker = ImprovementBlocker.from(json.optString("blocker")),
                reason = json.optString("reason"),
                recommendation = json.optString("recommendation"),
                priority = ImprovementPriority.from(json.optString("priority")),
                status = ImprovementStatus.from(json.optString("status")) ?: ImprovementStatus.PENDING,
                evidence = json.optString("evidence"),
                createdAt = created,
                updatedAt = json.optLong("updatedAt", created),
                lastRemindedAt = json.optLong("lastRemindedAt")
            )
        }
    }
}

/**
 * Local, bounded backlog for user-requested outcomes that Rumin could not complete.
 * It does not grant permissions, change settings, install updates, or retry side effects.
 */
internal object ProactiveImprovementEngine {
    private const val PREFS = "rumin_proactive_improvements"
    private const val KEY_TASKS = "tasks"
    private const val MAX_TASKS = 100

    /** Only concrete, structured evidence codes may produce a specific diagnosis. */
    fun diagnose(evidenceCode: String): ImprovementBlocker =
        ImprovementBlocker.from(evidenceCode)

    fun create(
        context: Context,
        goal: String,
        blockerCode: String,
        reason: String,
        recommendation: String,
        priorityCode: String,
        evidence: String = ""
    ): ImprovementTask? {
        val cleanGoal = goal.trim().take(1000)
        if (cleanGoal.isBlank()) return null
        val now = System.currentTimeMillis()
        val task = ImprovementTask(
            id = java.util.UUID.randomUUID().toString(),
            goal = cleanGoal,
            blocker = diagnose(blockerCode),
            reason = reason.trim().take(1200),
            recommendation = recommendation.trim().take(1200),
            priority = ImprovementPriority.from(priorityCode),
            status = ImprovementStatus.PENDING,
            evidence = evidence.trim().take(1000),
            createdAt = now,
            updatedAt = now,
            lastRemindedAt = 0L
        )
        val current = read(context).toMutableList()
        current.add(task)
        return if (write(context, current)) task else null
    }

    fun list(context: Context): List<ImprovementTask> = read(context)
        .sortedWith(compareByDescending<ImprovementTask> { it.priority.ordinal }
            .thenBy { it.createdAt })

    fun updateStatus(context: Context, id: String, statusCode: String): Boolean {
        val status = ImprovementStatus.from(statusCode) ?: return false
        val current = read(context).toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return false
        val old = current[index]
        current[index] = old.copy(status = status, updatedAt = System.currentTimeMillis())
        return write(context, current)
    }

    /** Pending/in-progress items eligible to be surfaced; caller controls when to remind. */
    fun reminderCandidates(context: Context, now: Long = System.currentTimeMillis(),
                           minimumIntervalMs: Long = 24L * 60L * 60L * 1000L): List<ImprovementTask> =
        list(context).filter {
            it.status == ImprovementStatus.PENDING || it.status == ImprovementStatus.IN_PROGRESS ||
                it.status == ImprovementStatus.BLOCKED
        }.filter { it.lastRemindedAt == 0L || now - it.lastRemindedAt >= minimumIntervalMs }

    fun markReminded(context: Context, id: String, now: Long = System.currentTimeMillis()): Boolean {
        val current = read(context).toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return false
        current[index] = current[index].copy(lastRemindedAt = now, updatedAt = now)
        return write(context, current)
    }

    private fun read(context: Context): List<ImprovementTask> = try {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TASKS, "[]").orEmpty()
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val task = ImprovementTask.fromJson(array.optJSONObject(i) ?: continue)
                if (task != null) add(task)
            }
        }
    } catch (_: Exception) { emptyList() }

    private fun write(context: Context, tasks: List<ImprovementTask>): Boolean = try {
        val array = JSONArray()
        tasks.takeLast(MAX_TASKS).forEach { array.put(it.toJson()) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TASKS, array.toString()).commit()
    } catch (_: Exception) { false }
}
