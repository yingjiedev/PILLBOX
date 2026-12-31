package com.pillbox.core.model.period

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * 月历布局。
 *
 * 以周一为第一列，按真实星期与月长生成：首行补上月留白，末行补下月留白。
 * 这里只负责「哪一天落在哪一格」，不持有记录状态，界面据此渲染。
 *
 * @param month 要生成的月份。
 */
class MonthGrid(val month: YearMonth) {

    private val firstDay: LocalDate = month.atDay(1)

    /** 首行留白格数（0 表示 1 日正好是周一）。 */
    val leadingBlanks: Int = firstDay.dayOfWeek.value - DayOfWeek.MONDAY.value

    /** 当月天数，闰年 2 月为 29。 */
    val daysInMonth: Int = month.lengthOfMonth()

    /** 完整周数，留白计入。 */
    val rows: Int = (leadingBlanks + daysInMonth + 6) / 7

    /** 整周展示时包含相邻月份的日期。编辑器仍用 [dateAt] 留空非本月的格子。 */
    val firstVisibleDate: LocalDate = firstDay.minusDays(leadingBlanks.toLong())

    /** 只展开当前网格覆盖的日期，持续中的区间最多显示到今天。 */
    fun bleedingDates(periods: List<BleedingPeriod>, today: LocalDate): Set<LocalDate> {
        val last = firstVisibleDate.plusDays(rows * 7L - 1)
        return buildSet {
            for (period in periods) {
                val start = maxOf(period.startDate, firstVisibleDate)
                val end = minOf(period.endDate ?: today, last)
                for (day in start.toEpochDay()..end.toEpochDay()) add(LocalDate.ofEpochDay(day))
            }
        }
    }

    /** 第 [row] 行、第 [column] 列（均从 0 起）的日期；留白格为 null。 */
    fun dateAt(row: Int, column: Int): LocalDate? {
        require(row in 0 until rows) { "row $row 超出 $month 的 $rows 行" }
        require(column in 0..6) { "column $column 超出 0..6" }
        val day = row * 7 + column - leadingBlanks + 1
        return if (day in 1..daysInMonth) month.atDay(day) else null
    }

    /** 按行展开的日期，留白为 null，长度为 [rows] × 7。 */
    fun cells(): List<LocalDate?> =
        (0 until rows).flatMap { row -> (0..6).map { column -> dateAt(row, column) } }
}
