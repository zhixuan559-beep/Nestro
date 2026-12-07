package app.nestro.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CalendarScheduleToolTest {

    private val zone = ZoneId.of("UTC")
    private val now = 1_700_000_000_000L

    @Test
    fun buildEventSupportsDelayMinutesAndRecurrence() {
        val event = CalendarScheduleToolParser.buildEvent(
            arguments = mapOf(
                "__nestro_project_id" to "proj-1",
                "title" to "每日晨报",
                "prompt" to "总结今日待办与重点邮件",
                "delay_minutes" to "30",
                "recurrence" to "daily"
            ),
            nowMillis = now,
            zoneId = zone,
            eventId = "evt-1"
        )

        assertEquals("evt-1", event.id)
        assertEquals("每日晨报", event.title)
        assertEquals("总结今日待办与重点邮件", event.automationPrompt)
        assertEquals("proj-1", event.automationProjectId)
        assertEquals(now + 30 * 60_000L, event.startAt)
        assertEquals(CalendarRules.DAILY, event.recurrence)
        assertEquals(0, event.automationDelayMinutes)
    }

    @Test
    fun buildEventParsesIsoAndSpaceTimestampsWithRelativeOffset() {
        val isoEvent = CalendarScheduleToolParser.buildEvent(
            arguments = mapOf(
                "__nestro_project_id" to "default",
                "title" to "ISO任务",
                "prompt" to "执行检查",
                "start_at_iso" to "2026-12-08T09:30:00Z",
                "delay_minutes" to "-15"
            ),
            nowMillis = now,
            zoneId = zone,
            eventId = "evt-iso"
        )
        val expectedIsoMs = LocalDateTime.of(2026, 12, 8, 9, 30)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedIsoMs, isoEvent.startAt)
        assertEquals(-15, isoEvent.automationDelayMinutes)

        val spaceEvent = CalendarScheduleToolParser.buildEvent(
            arguments = mapOf(
                "__nestro_project_id" to "default",
                "title" to "简写时间任务",
                "prompt" to "发送提醒",
                "start_at_iso" to "2026-12-08 10:15"
            ),
            nowMillis = now,
            zoneId = zone,
            eventId = "evt-space"
        )
        val expectedSpaceMs = LocalDateTime.of(2026, 12, 8, 10, 15)
            .atZone(zone).toInstant().toEpochMilli()
        assertEquals(expectedSpaceMs, spaceEvent.startAt)
    }

    @Test
    fun buildEventRejectsMissingFieldsOrInvalidDelay() {
        assertThrows(IllegalStateException::class.java) {
            CalendarScheduleToolParser.buildEvent(
                mapOf("title" to "缺项目", "prompt" to "run", "delay_minutes" to "5"),
                nowMillis = now,
                zoneId = zone
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            CalendarScheduleToolParser.buildEvent(
                mapOf(
                    "__nestro_project_id" to "default",
                    "title" to "零延迟",
                    "prompt" to "run",
                    "delay_minutes" to "0"
                ),
                nowMillis = now,
                zoneId = zone
            )
        }
        assertThrows(IllegalStateException::class.java) {
            CalendarScheduleToolParser.buildEvent(
                mapOf(
                    "__nestro_project_id" to "default",
                    "title" to "缺时间",
                    "prompt" to "run"
                ),
                nowMillis = now,
                zoneId = zone
            )
        }
    }

    @Test
    fun filterAndFormatProjectTasksIsolatesProjectAndFormatsSummary() {
        val t1 = CalendarScheduleToolParser.buildEvent(
            mapOf("__nestro_project_id" to "proj-a", "title" to "晚间任务", "prompt" to "整理日报", "delay_minutes" to "60"),
            nowMillis = now,
            zoneId = zone,
            eventId = "a-late"
        )
        val t2 = CalendarScheduleToolParser.buildEvent(
            mapOf("__nestro_project_id" to "proj-a", "title" to "早间任务", "prompt" to "同步进度", "delay_minutes" to "10"),
            nowMillis = now,
            zoneId = zone,
            eventId = "a-early"
        )
        val completedTask = t2.copy(id = "a-done", title = "已完成任务", completed = true)
        val otherProject = CalendarScheduleToolParser.buildEvent(
            mapOf("__nestro_project_id" to "proj-b", "title" to "别项目", "prompt" to "不可见", "delay_minutes" to "5"),
            nowMillis = now,
            zoneId = zone,
            eventId = "b-1"
        )
        val plainCalendarEvent = CalendarEvent(
            id = "plain-1",
            title = "普通日程",
            description = "",
            location = "",
            startAt = now + 5_000L,
            endAt = now + 35_000L,
            allDay = false,
            recurrence = CalendarRules.NONE,
            reminderMinutes = 10,
            completed = false,
            createdAt = now,
            updatedAt = now
        )

        val active = CalendarScheduleToolParser.filterProjectTasks(
            listOf(t1, completedTask, otherProject, plainCalendarEvent, t2),
            projectId = "proj-a"
        )
        assertEquals(listOf("a-early", "a-late"), active.map { it.id })

        val withCompleted = CalendarScheduleToolParser.filterProjectTasks(
            listOf(t1, completedTask, otherProject, plainCalendarEvent, t2),
            projectId = "proj-a",
            includeCompleted = true
        )
        assertEquals(3, withCompleted.size)

        val formatted = CalendarScheduleToolParser.formatTaskList(active, now)
        assertTrue(formatted.contains("id=a-early; title=早间任务"))
        assertTrue(formatted.contains("id=a-late; title=晚间任务"))
        assertEquals("当前项目没有定时自动任务。", CalendarScheduleToolParser.formatTaskList(emptyList(), now))
    }

    @Test
    fun resolveDeleteTargetIdMatchesProjectScopedIdOrUniqueTitle() {
        val taskA1 = CalendarScheduleToolParser.buildEvent(
            mapOf("__nestro_project_id" to "proj-a", "title" to "提醒喝水", "prompt" to "提醒喝水", "delay_minutes" to "15"),
            nowMillis = now,
            zoneId = zone,
            eventId = "a-1"
        )
        val taskA2 = CalendarScheduleToolParser.buildEvent(
            mapOf("__nestro_project_id" to "proj-a", "title" to "重复标题", "prompt" to "p1", "delay_minutes" to "20"),
            nowMillis = now,
            zoneId = zone,
            eventId = "a-2"
        )
        val taskA3 = CalendarScheduleToolParser.buildEvent(
            mapOf("__nestro_project_id" to "proj-a", "title" to "重复标题", "prompt" to "p2", "delay_minutes" to "25"),
            nowMillis = now,
            zoneId = zone,
            eventId = "a-3"
        )
        val taskB1 = CalendarScheduleToolParser.buildEvent(
            mapOf("__nestro_project_id" to "proj-b", "title" to "跨项目任务", "prompt" to "other", "delay_minutes" to "30"),
            nowMillis = now,
            zoneId = zone,
            eventId = "b-1"
        )
        val all = listOf(taskA1, taskA2, taskA3, taskB1)

        assertEquals(
            "a-1",
            CalendarScheduleToolParser.resolveDeleteTargetId(all, mapOf("__nestro_project_id" to "proj-a", "task_id" to "a-1"))
        )
        assertEquals(
            "a-1",
            CalendarScheduleToolParser.resolveDeleteTargetId(all, mapOf("__nestro_project_id" to "proj-a", "title" to "提醒喝水"))
        )
        assertThrows(IllegalStateException::class.java) {
            CalendarScheduleToolParser.resolveDeleteTargetId(all, mapOf("__nestro_project_id" to "proj-a", "task_id" to "b-1"))
        }
        assertThrows(IllegalStateException::class.java) {
            CalendarScheduleToolParser.resolveDeleteTargetId(all, mapOf("__nestro_project_id" to "proj-a", "title" to "重复标题"))
        }
        assertThrows(IllegalStateException::class.java) {
            CalendarScheduleToolParser.resolveDeleteTargetId(all, mapOf("__nestro_project_id" to "proj-a", "title" to "不存在"))
        }
    }
}
