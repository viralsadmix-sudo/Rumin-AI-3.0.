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
        val duplicate = current.firstOrNull {
            it.goal.equals(task.goal, ignoreCase = true) &&
                it.blocker == task.blocker &&
                it.status != ImprovementStatus.VERIFIED_COMPLETE
        }
        if (duplicate != null) return duplicate
        current.add(task)
        return if (write(context, current)) task else null
    }

    /** Convert only recognizable execution failures into actionable backlog entries. */
    fun recordExecutionFailure(context: Context, goal: String, action: String, message: String): ImprovementTask? {
        val text = message.lowercase()
        val blocker = when {
            listOf("permission denied", "permission not granted", "অনুমতি দেওয়া হয়নি",
                "অনুমতি মেলেনি", "অনুমতি দিন", "permission required").any { it in text } ->
                ImprovementBlocker.MISSING_PERMISSION
            listOf("not allowed on this device", "restricted by android", "os restriction",
                "সিস্টেম সীমাবদ্ধ", "android সীমাবদ্ধ", "সরাসরি পরিবর্তন করা যায় না").any { it in text } ->
                ImprovementBlocker.OS_RESTRICTION
            listOf("tool registry", "tool is not registered", "এই tool registry-তে কমান্ডটি নেই",
                "unsupported action", "capability unavailable").any { it in text } ->
                ImprovementBlocker.MISSING_CAPABILITY
            listOf("provider", "http 429", "http 503", "network", "timeout", "সংযোগ ব্যর্থ",
                "ইন্টারনেট", "সময়সীমা").any { it in text } ->
                if (text.contains("network") || text.contains("ইন্টারনেট") || text.contains("সংযোগ"))
                    ImprovementBlocker.NETWORK_UNAVAILABLE else ImprovementBlocker.PROVIDER_UNAVAILABLE
            listOf("foreground package", "ভুল অ্যাপ", "app state mismatch").any { it in text } ->
                ImprovementBlocker.APP_STATE_MISMATCH
            listOf("verify", "verification", "যাচাই করা যায়নি", "প্রমাণ পাওয়া যায়নি").any { it in text } ->
                ImprovementBlocker.VERIFICATION_FAILED
            else -> ImprovementBlocker.UNKNOWN
        }
        if (blocker == ImprovementBlocker.UNKNOWN) return null
        val recommendation = when (blocker) {
            ImprovementBlocker.MISSING_PERMISSION -> "প্রয়োজনীয় Android permission/Settings access পরীক্ষা করে বসের অনুমতি নিয়ে চালু করতে হবে।"
            ImprovementBlocker.OS_RESTRICTION -> "Android সংস্করণে সমর্থিত API ও নিরাপদ বিকল্প (যেমন Quick Settings) যাচাই করতে হবে।"
            ImprovementBlocker.MISSING_CAPABILITY -> "Native tool ও তার verification flow বাস্তবায়ন করে regression test যোগ করতে হবে।"
            ImprovementBlocker.PROVIDER_UNAVAILABLE -> "Provider health, quota, cooldown ও fallback পরীক্ষা করতে হবে।"
            ImprovementBlocker.NETWORK_UNAVAILABLE -> "নেটওয়ার্ক সংযোগ পুনরুদ্ধার করে নিরাপদে আবার চেষ্টা করতে হবে।"
            ImprovementBlocker.APP_STATE_MISMATCH -> "সঠিক foreground app/package নিশ্চিত করে নতুন screen snapshot নিতে হবে।"
            ImprovementBlocker.VERIFICATION_FAILED -> "Action-এর পর fresh screen evidence দিয়ে ফলাফল যাচাই করতে হবে।"
            else -> "লগ ও screen evidence দেখে প্রকৃত কারণ নির্ণয় করতে হবে।"
        }
        val safeGoal = goal.trim()
        if (safeGoal.isBlank()) return null
        return create(context, safeGoal, blocker.wireValue, message, recommendation,
            if (blocker == ImprovementBlocker.MISSING_PERMISSION || blocker == ImprovementBlocker.OS_RESTRICTION) "high" else "normal",
            "action=$action")
    }

    fun list(context: Context): List<ImprovementTask> =
        read(context).sortedWith(
            compareByDescending<ImprovementTask> { it.priority.ordinal }
                .thenBy { it.createdAt }
        )

    fun pendingCount(context: Context): Int =
        read(context).count { it.status != ImprovementStatus.VERIFIED_COMPLETE }

    fun hasVerificationEvidence(evidence: String): Boolean = evidence.isNotBlank()

    fun updateStatus(context: Context, id: String, statusCode: String, verificationEvidence: String = ""): Boolean {
        val status = ImprovementStatus.from(statusCode) ?: return false
        val evidence = verificationEvidence.trim().take(1000)
        if (status == ImprovementStatus.VERIFIED_COMPLETE && !hasVerificationEvidence(evidence)) return false
        val current = read(context).toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return false
        val old = current[index]
        current[index] = old.copy(
            status = status,
            evidence = if (status == ImprovementStatus.VERIFIED_COMPLETE) evidence else old.evidence,
            updatedAt = System.currentTimeMillis()
        )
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
