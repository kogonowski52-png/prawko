package pl.prawko.app.domain.promo

import kotlinx.coroutines.flow.StateFlow

internal enum class PromoLifetimeSource { CODE, ADMIN }

internal data class PromoTerm(
    val until: Long?,
    val timedUntil: Long? = until,
    val lifetimeSource: PromoLifetimeSource? = null,
) {
    val lifetime: Boolean get() = until == null
}

internal enum class PromoResult {
    IDLE, ACTIVATED, INVALID_CODE, ALREADY_USED, EXPIRED_CODE, LIMIT_REACHED, DISABLED_CODE, NOT_STARTED,
    ALREADY_ACTIVATED, ALREADY_LIFETIME, RATE_LIMITED, OFFLINE, UNAVAILABLE, UNAUTHORIZED, ACCOUNT_NOT_FOUND,
    RECOVERY_INVALID, RECOVERY_SET, RESTORED, ACCOUNT_IN_USE, REQUEST_CONFLICT, OK,
}

internal data class PromoState(
    val accountId: String? = null,
    val term: PromoTerm? = null,
    val verifiedNow: Long? = null,
    val expired: Boolean = false,
    val needsRefresh: Boolean = false,
    val recoverySet: Boolean = false,
    val recoveryKey: String? = null,
    val busy: Boolean = false,
    val result: PromoResult = PromoResult.IDLE,
)

internal interface PromoAccess {
    val state: StateFlow<PromoState>
    fun hasAccess(): Boolean
    fun refresh()
    fun register()
    fun redeem(code: String)
    fun setRecoveryKey()
    fun restore(key: String)
    fun hideRecoveryKey()
}
