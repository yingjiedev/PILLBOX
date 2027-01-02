package com.pillbox.core.model.period

/** 独立于痛经、情绪、精力、睡眠。枚举名用于持久化，顺序只决定初始排列。 */
enum class CommonSymptom(val label: String) {
    HEADACHE("头痛"),
    BACKACHE("腰酸"),
    BLOATING("腹胀"),
    NAUSEA("恶心"),
    FATIGUE("乏力"),
    DIARRHEA("腹泻"),
}

/** 排序保留隐藏项的位置，全部隐藏也属于有效设置。 */
data class CommonSymptomPreferences(
    val order: List<CommonSymptom> = CommonSymptom.entries,
    val visible: Set<CommonSymptom> = CommonSymptom.entries.take(4).toSet(),
)
