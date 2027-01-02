package com.pillbox.app

import android.content.Context
import com.pillbox.feature.today.TodayCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 仅存放今日卡片的顺序。缺省表示原布局，空字符串表示主动隐藏了全部卡片。 */
internal class TodayCardPreferences(context: Context) {
    private val preferences = context.getSharedPreferences("today_cards", Context.MODE_PRIVATE)

    fun read(): List<TodayCard> = decodeCards(preferences.all[VISIBLE] as? String)

    suspend fun save(cards: List<TodayCard>): Boolean = withContext(Dispatchers.IO) {
        if (cards.distinct().size != cards.size) return@withContext false
        val previous = preferences.all[VISIBLE] as? String
        val encoded = cards.joinToString(",") { it.name }
        if (preferences.edit().putString(VISIBLE, encoded).commit()) return@withContext true

        // commit 失败时内存值可能已经改变。恢复旧值，让重试确实写盘。
        preferences.edit().putString(VISIBLE, previous).commit()
        false
    }

    fun clear() {
        preferences.edit().remove(VISIBLE).apply()
    }

    private companion object {
        const val VISIBLE = "visible"
    }
}

internal fun decodeCards(value: String?): List<TodayCard> {
    if (value == null) return TodayCard.entries
    if (value.isEmpty()) return emptyList()
    val cards = value.split(',').map { name ->
        TodayCard.entries.firstOrNull { it.name == name } ?: return TodayCard.entries
    }
    return if (cards.distinct().size == cards.size) cards else TodayCard.entries
}
