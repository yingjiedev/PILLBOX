package com.pillbox.core.model.period

import com.pillbox.core.model.store.RecoverableStore
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 经期模块的内存快照。
 *
 * 出血区间、每日量值、快记和备注共用一份快照。
 */
data class PeriodRecords(
    val periods: List<BleedingPeriod> = emptyList(),
    val symptoms: List<SymptomDay> = emptyList(),
    val amounts: Map<LocalDate, BleedingAmount> = emptyMap(),
    val notes: Map<LocalDate, PrivateNote> = emptyMap(),
    val commonSymptoms: Map<LocalDate, Set<CommonSymptom>> = emptyMap(),
    val commonPreferences: CommonSymptomPreferences = CommonSymptomPreferences(),
    /** 从第几天起询问结束日，0 关闭。旧记录默认第 8 天。 */
    val endCheckThreshold: Int = 8,
    /** 每段记录下次可提示的本地日期。时区变化不重写已保存的日期。 */
    val endCheckDeferrals: Map<String, LocalDate> = emptyMap(),
)

/** 避免调试输出或包含快照的异常信息带出正文。 */
data class PrivateNote(val text: String) {
    init {
        require(text.isNotBlank())
    }

    override fun toString(): String = "PrivateNote(…)"
}

/**
 * 经期是唯一业务写入方。
 *
 * 与药盒的 [com.pillbox.core.model.medbox.PillboxStore] 同构：
 * 实现可先发布内存快照、再异步落库；读取方只看这份快照。
 */
interface PeriodStore : RecoverableStore {

    /** 当前快照。读取成功前不能将占位快照视为没有记录。 */
    val records: StateFlow<PeriodRecords>

    /** 提交一份新快照；返回 false 表示未能接受，调用方保留上一份记录。 */
    fun save(records: PeriodRecords): Boolean

    /** 清除数据后复位内存快照；持久化清理由存储层负责。 */
    fun clear() {
        save(PeriodRecords())
    }
}

/** 内存态 Store，供测试与联调使用。 */
class InMemoryPeriodStore(initial: PeriodRecords = PeriodRecords()) : PeriodStore {

    private val state = MutableStateFlow(initial)

    override val records: StateFlow<PeriodRecords> = state.asStateFlow()

    override fun save(records: PeriodRecords): Boolean {
        state.value = records
        return true
    }
}
