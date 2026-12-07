package com.pillbox.core.model.privacy

import com.pillbox.core.model.medbox.PillKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 锁屏文案默认使用通用措辞，不泄漏健康信息。
 */
class ReminderNotificationTextTest {

    private val date: LocalDate = LocalDate.of(2026, 12, 7)

    @Test
    fun `默认设置只输出通用措辞`() {
        val text = ReminderNotificationText.of(
            privacy = PrivacySettings(),
            date = date,
            pillIndex = 13,
            pillKind = PillKind.ACTIVE,
        )

        assertEquals(ReminderNotificationText.GENERIC_TITLE, text.title)
        assertEquals(ReminderNotificationText.GENERIC_BODY, text.body)
        assertFalse(text.body.contains("12"))
        assertFalse(text.body.contains("13"))
        assertFalse(text.body.contains(PillKind.ACTIVE.label))
    }

    @Test
    fun `显式关闭详细内容时仍为通用措辞`() {
        val text = ReminderNotificationText.of(
            privacy = PrivacySettings(showReminderDetailsOnLockScreen = false),
            date = date,
            pillIndex = 13,
            pillKind = PillKind.ACTIVE,
        )

        assertEquals(ReminderNotificationText.GENERIC_TITLE, text.title)
        assertFalse(text.body.contains("13"))
    }

    @Test
    fun `用户开启后才带日期与粒序`() {
        val text = ReminderNotificationText.of(
            privacy = PrivacySettings(showReminderDetailsOnLockScreen = true),
            date = date,
            pillIndex = 13,
            pillKind = PillKind.ACTIVE,
        )

        assertTrue(text.body.contains("12月7日"))
        assertTrue(text.body.contains("第 13 粒"))
        assertTrue(text.body.contains(PillKind.ACTIVE.label))
    }
}
