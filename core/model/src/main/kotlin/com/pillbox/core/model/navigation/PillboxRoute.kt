package com.pillbox.core.model.navigation

import java.time.LocalDate

/**
 * 路由表。
 *
 * 与 [跨模块约定 §4.1](https://github.com/yingjiedev/PILLBOX/blob/main/docs/module-contracts.md) 对齐。
 * 带日期的 `pillbox/date/...` 与 `period/date/...` 会被通知与卡片触发。
 */
object PillboxRoute {

    /** 今日页。 */
    const val TODAY = "today"

    /** 药盒当前板。 */
    const val PILLBOX = "pillbox"

    /** 药盒并定位到该日期所在药板。 */
    const val PILLBOX_DATE = "pillbox/date/{date}"

    /** 经期月历。 */
    const val PERIOD = "period"

    /** 月历选中该日期，症状面板同步。 */
    const val PERIOD_DATE = "period/date/{date}?section={section}"

    /** 专注页。 */
    const val FOCUS = "focus"

    /**
     * 设置：隐私默认与本机数据。
     *
     * 不属于底部四个入口，从今日页进入。
     */
    const val SETTINGS = "settings"

    /** 生成带日期的药盒路由。 */
    fun pillboxDate(date: LocalDate): String = "pillbox/date/$date"

    /** 生成带日期的经期路由。 */
    fun periodDate(date: LocalDate, section: PeriodSection = PeriodSection.CALENDAR): String =
        "period/date/$date?section=${section.name}"
}

enum class PeriodSection { CALENDAR, BLEEDING, SYMPTOMS }
