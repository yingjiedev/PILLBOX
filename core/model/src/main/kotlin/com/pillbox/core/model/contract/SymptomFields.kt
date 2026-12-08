package com.pillbox.core.model.contract

import com.pillbox.core.model.period.EnergyLevel
import com.pillbox.core.model.period.MoodLevel
import com.pillbox.core.model.period.PainLevel
import com.pillbox.core.model.period.SleepLevel
import com.pillbox.core.model.period.SymptomDay

/**
 * 快记字段与取值之间的读写规则。
 *
 * 放在契约包是因为它们同时涉及字段（[SymptomField]）与当天的记录（[SymptomDay]），
 * 界面与业务模块共用同一套映射，避免两边各写一份。
 */

/** 该字段的可选值，按展示顺序排列。 */
fun SymptomField.levels(): List<SymptomLevel> = when (this) {
    SymptomField.PAIN -> PainLevel.entries.map { SymptomLevel.Pain(it) }
    SymptomField.MOOD -> MoodLevel.entries.map { SymptomLevel.Mood(it) }
    SymptomField.ENERGY -> EnergyLevel.entries.map { SymptomLevel.Energy(it) }
    SymptomField.SLEEP -> SleepLevel.entries.map { SymptomLevel.Sleep(it) }
}

/** 取值的中文文案。 */
val SymptomLevel.label: String
    get() = when (this) {
        is SymptomLevel.Pain -> level.label
        is SymptomLevel.Mood -> level.label
        is SymptomLevel.Energy -> level.label
        is SymptomLevel.Sleep -> level.label
    }

/**
 * 当天这一项的取值。
 *
 * null 表示未填写；用户主动选择的「无痛经」等状态返回对应取值。
 */
fun SymptomDay.levelOf(field: SymptomField): SymptomLevel? = when (field) {
    SymptomField.PAIN -> pain?.let { SymptomLevel.Pain(it) }
    SymptomField.MOOD -> mood?.let { SymptomLevel.Mood(it) }
    SymptomField.ENERGY -> energy?.let { SymptomLevel.Energy(it) }
    SymptomField.SLEEP -> sleep?.let { SymptomLevel.Sleep(it) }
}

/**
 * 合并一次填写。
 *
 * 只改动指定的那一项，其余三项保持原值；
 * [value] 为 null 表示清除该项，回到「未填写」。
 * 字段与取值类型不匹配时返回 null，由调用方拒绝这次写入，
 * 避免把别的字段的取值误当成清除。
 */
fun SymptomDay.merge(field: SymptomField, value: SymptomLevel?): SymptomDay? = when (field) {
    SymptomField.PAIN -> when (value) {
        null -> copy(pain = null)
        is SymptomLevel.Pain -> copy(pain = value.level)
        else -> null
    }

    SymptomField.MOOD -> when (value) {
        null -> copy(mood = null)
        is SymptomLevel.Mood -> copy(mood = value.level)
        else -> null
    }

    SymptomField.ENERGY -> when (value) {
        null -> copy(energy = null)
        is SymptomLevel.Energy -> copy(energy = value.level)
        else -> null
    }

    SymptomField.SLEEP -> when (value) {
        null -> copy(sleep = null)
        is SymptomLevel.Sleep -> copy(sleep = value.level)
        else -> null
    }
}
