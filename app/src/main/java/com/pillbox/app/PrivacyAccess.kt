package com.pillbox.app

/** 仅这三个本机选择可以持久化，验证会话不进入 Bundle 或备份。 */
internal data class AppPrivacyOptions(
    val locked: Boolean = false,
    val hideRecents: Boolean = false,
    val hideToday: Boolean = false,
)

internal enum class CredentialReason { OPEN, ENABLE, DISABLE }

/** 所有入口共享同一份会话。后台离开仅作废授权，不取消系统凭据页正在处理的请求。 */
internal data class PrivacyAccess(
    val options: AppPrivacyOptions? = null,
    val verified: Boolean = false,
    val request: CredentialReason? = null,
    val saving: Boolean = false,
    val enabling: Boolean = false,
    val error: String? = null,
) {
    val busy get() = saving || request != null
    val requiresUnlock get() = options?.locked == true || enabling
    val canEnter get() = options != null && (!requiresUnlock || verified) && request == null
    val protectRecents get() = options == null || options.locked || options.hideRecents ||
        request == CredentialReason.ENABLE || saving

    fun start(reason: CredentialReason): PrivacyAccess {
        val current = options ?: return this
        if (busy) return this
        val allowed = when (reason) {
            CredentialReason.OPEN -> current.locked && !verified
            CredentialReason.ENABLE -> !current.locked
            CredentialReason.DISABLE -> current.locked && verified
        }
        return if (allowed) copy(request = reason, verified = false, error = null) else this
    }

    fun stopped(changingConfiguration: Boolean): PrivacyAccess =
        if (changingConfiguration) this else copy(verified = false)

    fun externalChange(next: AppPrivacyOptions): PrivacyAccess {
        val current = options ?: return this
        if (current == next || busy) return this
        return copy(options = next, verified = verified && current.locked && next.locked, error = null)
    }

    fun result(success: Boolean): PrivacyAccess {
        val reason = request ?: return this
        if (!success) return copy(
            request = null, verified = false, error = "未通过系统验证，应用锁保持原设置。",
        )
        return copy(
            request = null, verified = true, saving = reason != CredentialReason.OPEN,
            enabling = reason == CredentialReason.ENABLE, error = null,
        )
    }

    fun saved(actual: AppPrivacyOptions?, failed: Boolean): PrivacyAccess = copy(
        options = actual,
        saving = false,
        enabling = false,
        verified = actual?.locked == true && verified,
        error = when {
            actual == null -> "无法读取隐私设置，请重试。"
            failed -> "隐私设置未保存，请重试。"
            else -> null
        },
    )
}
