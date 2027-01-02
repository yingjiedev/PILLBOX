package com.pillbox.core.model.focus

import kotlinx.coroutines.flow.StateFlow

data class FocusTag(val id: String, val name: String) {
    override fun toString(): String = "FocusTag(…)"

    companion object {
        fun validationError(name: String, tags: List<FocusTag>, editingId: String? = null): String? {
            val text = name.trim()
            return when {
                text.isEmpty() -> "请输入标签名称"
                name.any { it.isISOControl() || it == '\u2028' || it == '\u2029' } -> "标签名称不能换行或包含控制字符"
                text.codePointCount(0, text.length) > 16 -> "标签名称最多 16 个字"
                text == "全部" || text == "无标签" -> "请换一个名称"
                tags.any { it.id != editingId && it.name.equals(text, ignoreCase = true) } -> "已有同名标签"
                else -> null
            }
        }
    }
}

interface FocusTagStore {
    val tags: StateFlow<List<FocusTag>>
    suspend fun create(name: String): Boolean
    suspend fun rename(id: String, name: String): Boolean
    suspend fun delete(id: String): Boolean
}
