package com.pillbox.core.model.medbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * 药板断言，覆盖 [跨模块约定](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md) 的 T7、T8。
 */
class PillBoardTest {

    private val boardA = PillBoard(
        id = "brd_a",
        startDate = LocalDate.of(2026, 11, 25),
        pillCount = 28,
        activeCount = 24,
        createdAt = Instant.parse("2026-11-25T01:00:00Z"),
    )

    private val boardB = PillBoard(
        id = "brd_b",
        startDate = LocalDate.of(2026, 12, 23),
        pillCount = 28,
        activeCount = 24,
        createdAt = Instant.parse("2026-12-23T01:00:00Z"),
    )

    private val boardC = PillBoard(
        id = "brd_c",
        startDate = LocalDate.of(2028, 2, 20),
        pillCount = 28,
        activeCount = 24,
        createdAt = Instant.parse("2028-02-20T01:00:00Z"),
    )

    @Test
    fun `药板 A 覆盖到 12 月 22 日`() {
        assertEquals(LocalDate.of(2026, 12, 22), boardA.endDate)
    }

    @Test
    fun `基准日是药板 A 的第 13 粒`() {
        assertEquals(13, boardA.indexOf(LocalDate.of(2026, 12, 7)))
    }

    @Test
    fun `药板 A 的第 28 粒是安慰剂`() {
        assertEquals(PillKind.PLACEBO, boardA.kindOf(28))
    }

    @Test
    fun `药板 A 的第 13 粒是活性片`() {
        assertEquals(PillKind.ACTIVE, boardA.kindOf(13))
    }

    @Test
    fun `超出药板范围的日期没有粒序`() {
        assertNull(boardA.indexOf(LocalDate.of(2026, 11, 24)))
        assertNull(boardA.indexOf(LocalDate.of(2026, 12, 23)))
    }

    @Test
    fun `换板后日期落到新板且旧板不受影响`() {
        assertEquals(1, boardB.indexOf(LocalDate.of(2026, 12, 23)))
        assertEquals(13, boardA.indexOf(LocalDate.of(2026, 12, 7)))
    }

    @Test
    fun `跨年时粒序不重置`() {
        assertEquals(9, boardB.indexOf(LocalDate.of(2026, 12, 31)))
        assertEquals(10, boardB.indexOf(LocalDate.of(2027, 1, 1)))
    }

    @Test
    fun `闰日是独立一粒`() {
        assertEquals(10, boardC.indexOf(LocalDate.of(2028, 2, 29)))
        assertEquals(11, boardC.indexOf(LocalDate.of(2028, 3, 1)))
    }
}
