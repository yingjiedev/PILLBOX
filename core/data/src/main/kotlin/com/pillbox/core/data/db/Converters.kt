package com.pillbox.core.data.db

import androidx.room.TypeConverter
import com.pillbox.core.model.focus.FocusStatus
import com.pillbox.core.model.period.BleedingAmount
import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SleepLevel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * 类型转换。
 *
 * 日期与时点用 ISO-8601 / 毫秒存储，避免依赖时区；
 * 枚举按名称存储，未知名称会读取失败而不是静默变成 null——
 * 症状字段的 null 只表示「未填写」，不能被未知值复用。
 */
class Converters {

    @TypeConverter
    fun dateToString(value: LocalDate?): String? = value?.toString()

    @TypeConverter
    fun stringToDate(value: String?): LocalDate? = value?.let(LocalDate::parse)

    @TypeConverter
    fun instantToEpochMillis(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun epochMillisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun localTimeToString(value: LocalTime?): String? = value?.toString()

    @TypeConverter
    fun stringToLocalTime(value: String?): LocalTime? = value?.let(LocalTime::parse)

    @TypeConverter
    fun focusStatusToString(value: FocusStatus?): String? = value?.name

    @TypeConverter
    fun stringToFocusStatus(value: String?): FocusStatus? = value?.let(FocusStatus::valueOf)

    @TypeConverter
    fun bleedingAmountToString(value: BleedingAmount?): String? = value?.name

    @TypeConverter
    fun stringToBleedingAmount(value: String?): BleedingAmount? = value?.let(BleedingAmount::valueOf)

    @TypeConverter
    fun painLevelToString(value: PainLevel?): String? = value?.name

    @TypeConverter
    fun stringToPainLevel(value: String?): PainLevel? = value?.let(PainLevel::valueOf)

    @TypeConverter
    fun moodLevelToString(value: MoodLevel?): String? = value?.name

    @TypeConverter
    fun stringToMoodLevel(value: String?): MoodLevel? = value?.let(MoodLevel::valueOf)

    @TypeConverter
    fun energyLevelToString(value: EnergyLevel?): String? = value?.name

    @TypeConverter
    fun stringToEnergyLevel(value: String?): EnergyLevel? = value?.let(EnergyLevel::valueOf)

    @TypeConverter
    fun sleepLevelToString(value: SleepLevel?): String? = value?.name

    @TypeConverter
    fun stringToSleepLevel(value: String?): SleepLevel? = value?.let(SleepLevel::valueOf)
}
