package com.pillbox.app.reminder

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pillbox.app.R
import com.pillbox.core.model.clock.FixedClock
import com.pillbox.core.model.clock.MutableClock
import com.pillbox.core.model.medbox.InMemoryPillboxStore
import com.pillbox.core.model.medbox.PillKind
import com.pillbox.core.model.medbox.PillboxService
import com.pillbox.core.model.privacy.NotificationText
import com.pillbox.core.model.privacy.PrivacySettings
import com.pillbox.core.model.privacy.ReminderNotificationText
import com.pillbox.core.model.reminder.PermissionState
import com.pillbox.core.model.reminder.ReminderNotification
import com.pillbox.core.model.reminder.ReminderPlan
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 平台提醒调度的行为。
 *
 * 只验证「排期状态」与「通知内容」，
 * 闹钟真正到点由真机验收清单 B8、B9、B10 覆盖。
 */
@RunWith(AndroidJUnit4::class)
class ReminderSchedulerTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("Asia/Shanghai")
    // Real AlarmManager uses the device wall clock, not FixedClock. Place the
    // synthetic anchor in the future so no test alarm goes off during setup.
    private val fixtureDay = LocalDate.now(zone).plusDays(2)
    private val clock = FixedClock(
        instant = fixtureDay.atTime(9, 30).atZone(zone).toInstant(),
        zoneId = zone,
    )
    private val state = ReminderStateStore(context)
    private lateinit var scheduler: PlatformReminderScheduler

    @Before
    fun setUp() {
        awaitPlatformReminderTestStartup(context)
        scheduler = PlatformReminderScheduler(context, clock, state)
        scheduler.cancelAll()
        assertExpectedNotificationPermission(scheduler.permissionState() == PermissionState.GRANTED && scheduler.notificationChannel() != null)
    }

    @Test
    fun continuousBoardHasAnAlarmBeforeOpeningTheAppOnItsFirstDay() {
        val store = InMemoryPillboxStore()
        val module = PillboxService(clock, store)
        module.createBoard(fixtureDay, 28, continuous = true)
        module.updateReminder(true, LocalTime.of(20, 0))
        val current = store.records.value.boards.first()
        val next = store.records.value.boards.last()
        val tomorrow = next.startDate
        val day = tomorrow.toEpochDay()
        fun pending() = PendingIntent.getBroadcast(
            context, day.toInt(), Intent(context, ReminderAlarmReceiver::class.java).apply {
                action = ReminderIntents.ACTION_ALARM
                data = ReminderIntents.alarmUri(day)
            }, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            val plan = checkNotNull(module.reminderPlan(fixtureDay, fixtureDay.plusDays(6)))
            assertEquals(current.id, plan.boardIdsByDate[fixtureDay])
            assertEquals(next.id, plan.boardIdsByDate[tomorrow])
            scheduler.schedule(plan)
            assertNotNull(pending())
            module.setContinuous(current.id, false)
            scheduler.schedule(checkNotNull(module.reminderPlan(fixtureDay, fixtureDay.plusDays(6))))
            assertNull(pending())
            assertEquals(setOf(fixtureDay.toEpochDay()), state.scheduledDates())
            module.setContinuous(current.id, true)
            scheduler.schedule(checkNotNull(module.reminderPlan(fixtureDay, fixtureDay.plusDays(6))))
            val atFirstAlarm = FixedClock(tomorrow.atTime(20, 0).atZone(zone).toInstant(), zone)
            val restored = PillboxService(atFirstAlarm, store)
            val delivery = PlatformReminderScheduler(context, atFirstAlarm, ReminderStateStore(context))
            var posted = 0
            repeat(2) {
                delivery.postIfScheduled(tomorrow) {
                    assertEquals(next.id, restored.reminderPlan(tomorrow, tomorrow)?.boardIdsByDate?.get(tomorrow))
                    posted++
                    true
                }
            }
            assertEquals(1, posted)
            assertEquals(current.id, store.records.value.currentBoardId)
            restored.rollContinuous()
            assertEquals(next.id, store.records.value.currentBoardId)
            assertTrue(store.records.value.logs.isEmpty())
        } finally {
            scheduler.cancelAll()
        }
    }

    @Test
    fun 排期后已排日期被记录() {
        val dates = listOf(fixtureDay.plusDays(1), fixtureDay.plusDays(2))

        scheduler.schedule(plan(dates))

        assertEquals(dates.map { it.toEpochDay() }.toSet(), state.scheduledDates())
    }

    @Test
    fun 当日提醒改到过去后撤销原闹钟() {
        val today = clock.today()
        val day = today.toEpochDay()
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ReminderIntents.ACTION_ALARM
            data = ReminderIntents.alarmUri(day)
        }
        fun pending() = PendingIntent.getBroadcast(
            context,
            day.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )

        val evening = plan(listOf(today))
        scheduler.schedule(evening)
        assertNotNull(pending())
        scheduler.schedule(evening.copy(time = LocalTime.of(9, 0)))
        assertNull(pending())
    }

    @Test
    fun 重排后被移除的日期不再保留() {
        scheduler.schedule(plan(listOf(fixtureDay.plusDays(1), fixtureDay.plusDays(2))))

        scheduler.schedule(plan(listOf(fixtureDay.plusDays(2))))

        assertEquals(setOf(fixtureDay.plusDays(2).toEpochDay()), state.scheduledDates())
    }

    private fun channelNotifications() = NotificationManagerCompat.from(context).activeNotifications
        .filter { it.notification.channelId == ReminderNotifier.CHANNEL_ID }

    // System auto-group summaries are not app reminder deliveries. Keep exact
    // identity, count and timeout checks on every actual child; clear all raw
    // notifications (including any summary) when the fixture is withdrawn.
    private fun posted() = channelNotifications().filterNot {
        it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
    }

    private fun awaitPosted(expected: Map<Pair<String?, Int>, Long>) {
        fun ready(): Boolean {
            val children = posted()
            return children.size == expected.size &&
                children.associate { (it.tag to it.id) to it.notification.timeoutAfter } == expected &&
                (expected.isNotEmpty() || channelNotifications().isEmpty())
        }
        val deadline = SystemClock.elapsedRealtime() + 2_000
        while (!ready() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25)
        if (expected.size == 2 && ready()) {
            val settleDeadline = SystemClock.elapsedRealtime() + 750
            while (SystemClock.elapsedRealtime() < settleDeadline) {
                assertTrue("Both real daily notifications survive system grouping", ready())
                SystemClock.sleep(25)
            }
        }
        Log.i("ReminderSchedulerTest", "expected=$expected actual=" + channelNotifications().joinToString {
            "id=${it.id},tag=${it.tag},flags=${it.notification.flags},timeout=${it.notification.timeoutAfter}," +
                "summary=${it.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0}"
        })
        val children = posted()
        assertEquals(expected.size, children.size)
        assertEquals(expected, children.associate { (it.tag to it.id) to it.notification.timeoutAfter })
        if (expected.isEmpty()) assertTrue("No orphan group summary", channelNotifications().isEmpty())
    }

    private val trialIdentity = ReminderNotifier.CHANNEL_ID to 1

    @Test
    fun trialIsPrivateAndDoesNotConsumeOrReplaceDailyReminder() {
        val date = fixtureDay.plusDays(1)
        val day = date.toEpochDay()
        try {
            scheduler.schedule(plan(listOf(date)))
            if (scheduler.permissionState() != PermissionState.GRANTED || scheduler.notificationChannel() == null) {
                assertTrue(!scheduler.sendTest())
                awaitPosted(emptyMap())
                return
            }
            assertTrue(scheduler.sendTest())
            awaitPosted(mapOf(trialIdentity to 10_000L))
            val trial = posted().single().notification
            assertEquals(Notification.VISIBILITY_PRIVATE, trial.visibility)
            assertEquals(10_000L, trial.timeoutAfter)
            assertEquals("这是每日提醒的通知效果。", trial.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            assertNull(trial.contentIntent)
            assertTrue(trial.actions.isNullOrEmpty())
            assertEquals(setOf(day), state.scheduledDates())
            assertTrue(state.notifiedDates().isEmpty())

            scheduler.postIfScheduled(date) {
                ReminderNotifier.post(
                    context, ReminderNotification(date, "brd_a"),
                    NotificationText(ReminderNotificationText.GENERIC_TITLE, ReminderNotificationText.GENERIC_BODY),
                    showDetails = false,
                )
            }
            assertEquals(setOf(day), state.notifiedDates())
            assertTrue(scheduler.sendTest())
            awaitPosted(mapOf(trialIdentity to 10_000L, (null to notificationId(date)) to 0L))
            assertNotNull(posted().single { it.id == notificationId(date) }.notification.contentIntent)
            assertEquals(setOf(day), state.notifiedDates())
        } finally {
            scheduler.cancelAll()
            awaitPosted(emptyMap())
        }
    }

    @Test
    fun 取消全部后不残留已排日期与通知() {
        val date = fixtureDay.plusDays(1)
        scheduler.schedule(plan(listOf(date)))
        state.addNotifiedDate(date.toEpochDay())
        val sent = ReminderNotifier.post(
            context = context,
            notification = ReminderNotification(localDate = date, boardId = "brd_a"),
            text = NotificationText(ReminderNotificationText.GENERIC_TITLE, ReminderNotificationText.GENERIC_BODY),
            showDetails = false,
        )

        scheduler.cancelAll()

        assertTrue(state.scheduledDates().isEmpty())
        assertTrue(state.notifiedDates().isEmpty())
        // 以同渠道的后续投递作为同步点，避免在系统尚未处理首条通知时就判定撤销成功。
        if (sent) {
            try {
                assertTrue(scheduler.sendTest())
                awaitPosted(mapOf(trialIdentity to 10_000L))
            } finally {
                scheduler.cancelAll()
            }
        }
        awaitPosted(emptyMap())
    }

    @Test
    fun 取消全部排期不清除已询问权限的状态() {
        state.markPermissionAsked()
        scheduler.schedule(plan(listOf(fixtureDay.plusDays(1))))

        scheduler.cancelAll()

        // 关提醒、清数据都会走 cancelAll；忘记「问过权限」会让系统弹窗重复出现。
        assertTrue(state.hasAskedPermission())
        assertTrue(state.scheduledDates().isEmpty())
    }

    @Test
    fun 通知默认使用通用措辞且不带日期与粒序() {
        val date = LocalDate.of(2026, 12, 7)

        val generic = ReminderNotificationText.of(
            privacy = PrivacySettings(),
            date = date,
            pillIndex = 13,
            pillKind = PillKind.ACTIVE,
        )

        assertEquals(ReminderNotificationText.GENERIC_TITLE, generic.title)
        val appName = context.getString(R.string.app_name)
        assertEquals("打开「$appName」，查看今天的安排", generic.body)
        assertTrue(!generic.body.contains("13"))
    }

    @Test
    fun 读取中关闭锁屏详情后旧快照只能发送通用提醒() = runBlocking {
        val details = PrivacySettings(showReminderDetailsOnLockScreen = true)
        val delivered = mutableListOf<PrivacySettings>()
        ReminderNotifier.deliverWithPrivacy(read = {
            // 模拟数据库已读取旧值，用户在返回结果前关闭了锁屏详情。
            ReminderNotifier.hidePostedDetails(context)
            details
        }) { delivered.add(it) }
        assertEquals(listOf(PrivacySettings()), delivered)

        ReminderNotifier.deliverWithPrivacy(read = { details }) { delivered.add(it) }
        assertEquals(listOf(PrivacySettings(), details), delivered)
    }

    @Test
    fun 隐私读取失败时回退通用提醒但广播超时不再投递() = runBlocking {
        val delivered = mutableListOf<PrivacySettings>()
        ReminderNotifier.deliverWithPrivacy(read = { error("synthetic read failure") }) {
            delivered.add(it)
        }
        val cancelled = runCatching {
            ReminderNotifier.deliverWithPrivacy(read = { throw CancellationException("timeout") }) {
                delivered.add(it)
            }
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(listOf(PrivacySettings()), delivered)
    }

    @Test
    fun 用户开启详细内容后通知带日期与粒序() {
        val text = ReminderNotificationText.of(
            privacy = PrivacySettings(showReminderDetailsOnLockScreen = true),
            date = LocalDate.of(2026, 12, 7),
            pillIndex = 13,
            pillKind = PillKind.ACTIVE,
        )

        assertTrue(text.body.contains("13"))
        assertTrue(text.body.contains("活性片"))
    }

    @Test
    fun 通知点击带上要打开的服药日期() {
        val date = LocalDate.of(2026, 12, 7)

        val intent = ReminderIntents.openDateIntent(context, date)

        assertEquals(date, ReminderIntents.extractOpenDate(intent))
    }

    @Test
    fun 没有日期时深链解析为null() {
        assertNull(ReminderIntents.extractOpenDate(null))
    }

    @Test
    fun 通知权限状态与系统一致() {
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val state = scheduler.permissionState()

        if (granted) {
            assertEquals(com.pillbox.core.model.reminder.PermissionState.GRANTED, state)
        } else {
            assertTrue(
                state == com.pillbox.core.model.reminder.PermissionState.DENIED ||
                    state == com.pillbox.core.model.reminder.PermissionState.NOT_REQUESTED,
            )
        }
    }

    @Test
    fun snoozeSurvivesMidnightWithoutReplacingTomorrowsAlarmOrReusingOldActions() {
        val date = fixtureDay
        val time = LocalTime.of(23, 55)
        val atNight = MutableClock(date.atTime(time).atZone(zone).toInstant(), zone)
        val records = InMemoryPillboxStore()
        val module = PillboxService(atNight, records)
        module.createBoard(date, 1)
        module.updateReminder(true, time)
        val original = records.records.value
        val source = ReminderNotification(date, original.boards.single().id)
        val alarms = SystemReminderAlarms(context.getSystemService(AlarmManager::class.java))
        val allowed = scheduler.permissionState() == PermissionState.GRANTED && scheduler.notificationChannel() != null
        fun service() = SnoozeScheduler(context, atNight, alarms, { module }) { allowed }
        val first = service()
        fun alarm() = PendingIntent.getBroadcast(
            context, 0, ReminderIntents.snoozeAlarm(context, date),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            val tomorrow = date.plusDays(1)
            scheduler.schedule(plan(listOf(tomorrow)))
            val action = first.offer(source, time)
            if (!allowed) {
                assertNull(action)
                assertNull(alarm())
                return
            }
            checkNotNull(action)
            assertEquals(action, ReminderIntents.extractSnooze(ReminderIntents.snoozeIntent(context, action)))
            assertTrue(ReminderNotifier.post(
                context, source, NotificationText(ReminderNotificationText.GENERIC_TITLE, ReminderNotificationText.GENERIC_BODY),
                showDetails = false, snooze = action,
            ))
            awaitPosted(mapOf((null to notificationId(date)) to 0L))
            val daily = posted().single().notification
            assertEquals(Notification.VISIBILITY_PRIVATE, daily.visibility)
            assertEquals("稍后提醒", daily.actions.single().title.toString())
            assertTrue(daily.actions.single().actionIntent.isActivity)
            assertEquals(atNight.now().plusSeconds(600), first.request(action, 10))
            assertNotNull(alarm())
            assertNull(first.request(action, 60))
            val restored = service()
            restored.reconcile()
            assertNotNull(alarm())
            assertTrue(!restored.deliver(action) { _, _ -> error("提前投递") })
            atNight.advanceSeconds(600)
            var next: SnoozeAction? = null
            assertTrue(restored.deliver(action) { delivered, fresh ->
                assertEquals(source, delivered)
                next = fresh
                true
            })
            assertTrue(!restored.deliver(action) { _, _ -> error("重复投递") })
            assertEquals(setOf(tomorrow.toEpochDay()), state.scheduledDates())
            assertEquals(original, records.records.value)
            assertNotNull(restored.request(checkNotNull(next), 30))
            module.updateReminder(false, null)
            restored.reconcile()
            assertNull(alarm())
        } finally {
            first.clear()
            NotificationManagerCompat.from(context).cancel(notificationId(date))
            scheduler.cancelAll()
        }
    }

    private fun plan(dates: List<LocalDate>) = ReminderPlan(
        enabled = true,
        time = LocalTime.of(21, 0),
        boardIdsByDate = dates.associateWith { "brd_a" },
    )

    private fun notificationId(date: LocalDate): Int = date.toEpochDay().toInt() and 0x7FFFFFFF
}
