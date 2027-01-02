package com.pillbox.core.model.period

import java.time.LocalDate

/**
 * 出血区间。
 *
 * 按 `id` upsert，同一天允许多段；[endDate] 为 null 表示仍在进行。
 *
 * @param id 客户端生成的标识。
 * @param startDate 开始出血的本地日历日期。
 * @param endDate 结束日期；null 表示仍在进行，不写死成某个日期。
 */
data class BleedingPeriod(
    val id: String,
    val startDate: LocalDate,
    val endDate: LocalDate? = null,
) {
    /** 区间是否仍在进行。 */
    val isOngoing: Boolean get() = endDate == null

    /**
     * 区间覆盖的日期（含首尾）。
     *
     * [asOf] 用于展开仍在进行的区间：`endDate = null` 时算到该日期，
     * 但**不写回** [endDate]——进行中的记录不落成具体结束日。
     * 已结束的区间忽略 [asOf]。
     */
    fun dates(asOf: LocalDate): List<LocalDate> {
        val end = endDate ?: asOf
        if (end.isBefore(startDate)) return emptyList()
        return generateSequence(startDate) { it.plusDays(1) }
            .takeWhile { !it.isAfter(end) }
            .toList()
    }
}

/**
 * 痛经程度。
 *
 * null 表示未填写；[NONE] 是用户主动选择的「无痛经」，两者必须区分。
 */
enum class PainLevel(val label: String) {
    NONE("无痛经"),
    MILD("轻度痛经"),
    MODERATE("中度痛经"),
    SEVERE("重度痛经"),
}

/** 情绪状态。null 表示未填写。 */
enum class MoodLevel(val label: String) {
    CALM("平稳"),
    LOW("低落"),
    IRRITABLE("烦躁"),
}

/** 精力状态。null 表示未填写。 */
enum class EnergyLevel(val label: String) {
    HIGH("精力充沛"),
    MEDIUM("一般"),
    LOW("偏低"),
}

/** 睡眠状态。null 表示未填写。 */
enum class SleepLevel(val label: String) {
    GOOD("睡眠好"),
    NORMAL("一般"),
    BAD("睡眠差"),
}

/**
 * 某一天的经期状态快记。
 *
 * 四项各自可空，null 表示用户没填这一项；
 * 显式值表示用户主动选择，例如「无痛经」。
 */
data class SymptomDay(
    val date: LocalDate,
    val pain: PainLevel? = null,
    val mood: MoodLevel? = null,
    val energy: EnergyLevel? = null,
    val sleep: SleepLevel? = null,
) {
    /** 四项是否都未填写。 */
    val isEmpty: Boolean
        get() = pain == null && mood == null && energy == null && sleep == null
}

/**
 * 经期模块给今日页的摘要。
 */
sealed interface PeriodTodaySummary {

    /** 没有记录。 */
    data object NoRecord : PeriodTodaySummary

    /** 当前正在出血。 */
    data class Bleeding(
        val startedOn: LocalDate,
        val dayIndex: Int,
    ) : PeriodTodaySummary

    /** 最近一次出血已结束。 */
    data class LastEnded(
        val startDate: LocalDate,
        val endDate: LocalDate,
        val daysSinceEnd: Int,
    ) : PeriodTodaySummary {
        /** 一个自然日内开始、结束也计一天。 */
        val durationDays: Long get() = endDate.toEpochDay() - startDate.toEpochDay() + 1
    }
}

/** 当天的实际记录，不含日期估算。 */
data class PeriodDayReview(
    val bleedingDay: Int?,
    val amount: BleedingAmount?,
    val symptoms: SymptomDay?,
    val hasNote: Boolean,
    val commonSymptoms: Set<CommonSymptom>,
)
