package com.ruminai.app

import org.json.JSONObject
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Validates native tool requests and tracks verified task completion. */
internal data class AgentPlan(
    val taskId: String,
    val category: String,
    val action: String,
    val firstArgument: String,
    val secondArgument: String,
    val createdAt: Long
)

internal data class AgentLogEvent(
    val time: Long,
    val taskId: String,
    val action: String,
    val state: String,
    val detail: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("time", time).put("taskId", taskId).put("action", action)
        .put("state", state).put("detail", detail)
}

internal class AgentToolRegistry {
    private val commandTools = setOf(
        "schedule_reminder", "cancel_reminder", "list_reminders", "home", "back", "recents", "notifications", "quicksettings", "power",
        "writesettings", "volumeup", "volumedown", "volumemute", "volumeunmute",
        "alarm", "timer", "showalarms", "showtimers", "call", "sms", "reply_sms", "recent_calls", "list_notifications", "dialer",
        "accessibility", "notificationaccess", "apppermissions", "ttssettings",
        "settings", "wifi", "bluetooth", "display", "sound", "camera", "contacts",
        "open_app", "list_apps", "screenshot", "whatsapp_text", "whatsapp_business_text", "whatsapp_voice", "whatsapp_business_voice", "browser", "youtube", "facebook", "whatsapp", "instagram", "gmail",
        "playstore", "maps", "chatgpt"
    )
    private val accessibilityTools = setOf(
        "inspect_screen", "click_text", "tap", "long_press", "type_text", "swipe", "scroll_down", "scroll_up",
        "back", "home", "recents", "notifications", "quicksettings", "power"
    )

    fun contains(category: String, action: String): Boolean = when (category) {
        "command" -> action in commandTools
        "accessibility" -> action in accessibilityTools
        else -> false
    }
}

internal class AgentPlanner(private val registry: AgentToolRegistry) {
    fun createPlan(taskId: String, category: String, action: String, first: String, second: String): AgentPlan? {
        val normalizedCategory = category.trim().lowercase()
        val normalizedAction = action.trim().lowercase()
        if (taskId.isBlank() || !registry.contains(normalizedCategory, normalizedAction)) return null
        return AgentPlan(taskId, normalizedCategory, normalizedAction, first.take(2000), second.take(2000), System.currentTimeMillis())
    }
}

internal object AgentVerifier {
    fun verifyCallback(ok: Boolean, message: String): Boolean = ok && message.isNotBlank()
    fun verifyNativeJson(raw: String): Boolean = try {
        val result = JSONObject(raw)
        verifyCallback(result.optBoolean("ok", false), result.optString("message"))
    } catch (_: Exception) { false }
}

internal class AgentLogger(private val capacity: Int = 120) {
    private val events = ArrayDeque<AgentLogEvent>()
    @Synchronized fun record(event: AgentLogEvent) {
        events.addLast(event)
        while (events.size > capacity) events.removeFirst()
    }
    @Synchronized fun snapshot(): List<AgentLogEvent> = events.toList()
}

internal object AgentActionVerification {
    /** Dispatch acceptance alone is never proof; a fresh, non-empty UI fingerprint must change. */
    fun hasMeaningfulChange(beforeFingerprint: String?, afterFingerprint: String?): Boolean =
        !beforeFingerprint.isNullOrBlank() &&
            !afterFingerprint.isNullOrBlank() &&
            beforeFingerprint != afterFingerprint
}

internal class AgentExecutor(private val logger: AgentLogger) {
    private val running = ConcurrentHashMap<String, AgentPlan>()

    fun begin(plan: AgentPlan): Boolean {
        if (running.putIfAbsent(plan.taskId, plan) != null) return false
        logger.record(AgentLogEvent(System.currentTimeMillis(), plan.taskId, plan.action, "running", "Native tool execution started"))
        return true
    }

    fun complete(taskId: String, ok: Boolean, message: String, verificationPending: Boolean = false): Boolean {
        val plan = running.remove(taskId) ?: return false
        val verified = AgentVerifier.verifyCallback(ok, message)
        val state = when {
            verified && verificationPending -> "awaiting_verification"
            verified -> "succeeded"
            else -> "failed"
        }
        val detail = when (state) {
            "awaiting_verification" -> "Android accepted the action dispatch; a fresh screen check is still required"
            "succeeded" -> "Native callback verified"
            else -> "Native callback reported failure"
        }
        logger.record(AgentLogEvent(System.currentTimeMillis(), taskId, plan.action, state, detail))
        return verified
    }

    fun recentEvents(): List<AgentLogEvent> = logger.snapshot()
}

/**
 * Foundation v1: typed tool registry, one-action planning, execution lifecycle,
 * callback verification, and bounded in-memory audit events. Persistent logs,
 * multi-step model planning, and recovery are separate later modules.
 */
class AgentCore {
    private val logger = AgentLogger()
    private val registry = AgentToolRegistry()
    private val planner = AgentPlanner(registry)
    private val executor = AgentExecutor(logger)
    private val generatedIds = AtomicLong(0)

    fun begin(action: String, first: String, second: String, category: String, requestedTaskId: String): Boolean {
        val taskId = requestedTaskId.ifBlank { "agent-${generatedIds.incrementAndGet()}" }
        val plan = planner.createPlan(taskId, category, action, first, second)
        if (plan == null) {
            logger.record(AgentLogEvent(System.currentTimeMillis(), taskId, action.take(80), "rejected", "Tool is not registered"))
            return false
        }
        return executor.begin(plan)
    }

    fun complete(taskId: String, ok: Boolean, message: String, verificationPending: Boolean = false): Boolean =
        executor.complete(taskId, ok, message, verificationPending)

    internal fun recentEvents(): List<AgentLogEvent> = executor.recentEvents()
}
