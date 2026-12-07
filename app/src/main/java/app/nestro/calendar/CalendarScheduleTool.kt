package app.nestro.calendar

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Pure parser/validator for the `calendar.schedule` conversation tool so chat models
 * can create durable scheduled automation tasks after the manual automation UI is removed.
 */
internal object CalendarScheduleToolParser {
    private val LOCAL_ISO_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME
    private val SPACE_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun buildEvent(
        arguments: Map<String, String>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        eventId: String = UUID.randomUUID().toString()
    ): CalendarEvent {
        val projectId = arguments["__nestro_project_id"]?.trim()?.takeIf(String::isNotBlank)
            ?: error("缺少当前项目范围，无法创建定时任务")
        val title = arguments["title"]?.trim()?.takeIf(String::isNotBlank)
            ?: error("定时任务缺少 title")
        val prompt = arguments["prompt"]?.trim()?.takeIf(String::isNotBlank)
            ?: error("定时任务缺少 prompt")

        val rawStartMs = arguments["start_at_ms"]?.trim()?.takeIf(String::isNotBlank)?.toLongOrNull()
        val rawStartIso = arguments["start_at_iso"]?.trim()?.takeIf(String::isNotBlank)
        val rawDelayMinutes = arguments["delay_minutes"]?.trim()?.takeIf(String::isNotBlank)?.toIntOrNull()

        val hasExplicitStart = rawStartMs != null || rawStartIso != null
        val startAt = when {
            rawStartMs != null -> rawStartMs
            rawStartIso != null -> parseIsoTimestamp(rawStartIso, zoneId)
            rawDelayMinutes != null -> {
                require(rawDelayMinutes > 0) { "未指定开始时间时，delay_minutes 必须大于 0" }
                nowMillis + rawDelayMinutes * 60_000L
            }
            else -> error("定时任务缺少触发时间，请提供 start_at_iso、start_at_ms 或 delay_minutes")
        }

        val eventOffsetMinutes = if (hasExplicitStart) (rawDelayMinutes ?: 0) else 0
        val recurrence = arguments["recurrence"]?.trim()?.uppercase()?.ifBlank { CalendarRules.NONE }
            ?: CalendarRules.NONE
        val reminderMinutes = arguments["reminder_minutes"]?.trim()?.toIntOrNull() ?: -1

        val event = CalendarEvent(
            id = eventId,
            title = title.take(120),
            description = arguments["description"]?.trim().orEmpty().take(1_000),
            location = "",
            startAt = startAt,
            endAt = startAt + 30 * 60_000L,
            allDay = false,
            recurrence = recurrence,
            reminderMinutes = reminderMinutes,
            completed = false,
            createdAt = nowMillis,
            updatedAt = nowMillis,
            automationPrompt = prompt.take(12_000),
            automationProjectId = projectId,
            automationDelayMinutes = eventOffsetMinutes
        )
        CalendarRules.validate(event)?.let(::error)
        return event
    }

    /**
     * Filters scheduled automation tasks belonging to [projectId], sorted by next/start timestamp.
     */
    fun filterProjectTasks(
        events: List<CalendarEvent>,
        projectId: String,
        includeCompleted: Boolean = false
    ): List<CalendarEvent> {
        val cleanProjectId = projectId.trim()
        if (cleanProjectId.isBlank()) return emptyList()
        return events.asSequence()
            .filter { it.automationPrompt.isNotBlank() && it.automationProjectId == cleanProjectId }
            .filter { includeCompleted || !it.completed }
            .sortedWith(compareBy<CalendarEvent> { it.startAt }.thenBy { it.id })
            .toList()
    }

    /**
     * Formats project scheduled tasks into a concise model-readable summary.
     */
    fun formatTaskList(
        events: List<CalendarEvent>,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        if (events.isEmpty()) return "当前项目没有定时自动任务。"
        return events.joinToString("\n") { event ->
            val nextRunAt = CalendarRules.nextAutomationRunAt(event, nowMillis)
            "id=${event.id}; title=${event.title}; recurrence=${event.recurrence}; " +
                "status=${event.automationStatus}; completed=${event.completed}; " +
                "next_run_at=${nextRunAt ?: event.startAt}; prompt=${event.automationPrompt.take(120)}"
        }.take(12_000)
    }

    /**
     * Resolves a single project-scoped scheduled task ID for deletion from `task_id` or `title`.
     */
    fun resolveDeleteTargetId(
        events: List<CalendarEvent>,
        arguments: Map<String, String>
    ): String {
        val projectId = arguments["__nestro_project_id"]?.trim()?.takeIf(String::isNotBlank)
            ?: error("缺少当前项目范围，无法删除定时任务")
        val projectTasks = filterProjectTasks(events, projectId, includeCompleted = true)
        val rawId = arguments["task_id"]?.trim()?.takeIf(String::isNotBlank)
            ?: arguments["id"]?.trim()?.takeIf(String::isNotBlank)
        if (rawId != null) {
            return projectTasks.firstOrNull { it.id == rawId }?.id
                ?: error("当前项目不存在该定时任务：$rawId")
        }
        val rawTitle = arguments["title"]?.trim()?.takeIf(String::isNotBlank)
            ?: error("删除定时任务请提供 task_id 或 title")
        val matches = projectTasks.filter { it.title.equals(rawTitle, ignoreCase = true) }
        return when (matches.size) {
            0 -> error("当前项目未找到标题为「$rawTitle」的定时任务")
            1 -> matches.single().id
            else -> error("当前项目有多个同名定时任务「$rawTitle」，请提供 task_id 精确指定")
        }
    }

    private fun parseIsoTimestamp(raw: String, zoneId: ZoneId): Long {
        runCatching { Instant.parse(raw).toEpochMilli() }.onSuccess { return it }
        runCatching { LocalDateTime.parse(raw, LOCAL_ISO_FORMATTER).atZone(zoneId).toInstant().toEpochMilli() }
            .onSuccess { return it }
        runCatching { LocalDateTime.parse(raw, SPACE_DATE_TIME_FORMATTER).atZone(zoneId).toInstant().toEpochMilli() }
            .onSuccess { return it }
        error("无法解析时间格式：$raw（支持 ISO-8601 或 yyyy-MM-dd HH:mm）")
    }
}
