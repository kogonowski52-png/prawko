package pl.prawko.app.domain.premium

import kotlinx.coroutines.flow.StateFlow

internal const val PremiumProductId = "zdajko_premium"
internal const val LifetimeProductId = "zdajko_premium_lifetime"
internal const val PremiumPackage = "pl.prawko.app"
internal const val OfflineAccessSeconds = 24 * 60 * 60L

internal enum class PremiumPlan(val id: String, val period: String, val title: String, val duration: String, val purchaseLabel: String) {
    WEEK("week", "P1W", "7 DNI", "Dostęp na tydzień", "7 dni"),
    MONTH("month", "P1M", "1 MIESIĄC", "Dostęp przez miesiąc", "1 miesiąc"),
    QUARTER("quarter", "P3M", "3 MIESIĄCE", "Dostęp na trzy miesiące", "3 miesiące"),
}

internal data class PremiumPrice(val formatted: String, val micros: Long, val currency: String)

internal data class PremiumEntitlement(
    val tokenHash: String,
    val issuedAt: Long,
    val expiresAt: Long,
    val plan: PremiumPlan? = null,
    val paidUntil: Long? = null,
    val extendAfter: Long? = null,
) {
    val lifetime get() = plan == null
    fun validAt(now: Long) = now >= issuedAt && now < expiresAt && (paidUntil == null || now < paidUntil)
}

internal enum class BillingStatus {
    DISABLED, LOADING, READY, OFFLINE, UNAVAILABLE, DISCONNECTED, NO_PRODUCT, VERIFIER_UNAVAILABLE,
    PENDING, VERIFYING, CANCELED, PURCHASE_IN_PROGRESS, RESTORED, NO_PURCHASE, REVOKED, EXPIRED, RECHECK_REQUIRED, ERROR,
}

internal data class PremiumState(
    val entitlement: PremiumEntitlement? = null,
    val prices: Map<PremiumPlan, PremiumPrice> = emptyMap(),
    val status: BillingStatus = BillingStatus.LOADING,
    val busy: Boolean = false,
    val pending: Boolean = false,
    val checkoutAvailable: Boolean = false,
    val verifiedNow: Long = 0L,
    val testPrices: Boolean = false,
) {
    fun canBuy(plan: PremiumPlan): Boolean = plan in prices && checkoutAvailable && !busy && !pending &&
        status != BillingStatus.PURCHASE_IN_PROGRESS && entitlement?.lifetime != true &&
        (entitlement?.extendAfter ?: 0L) <= verifiedNow
}

internal interface BillingRepository {
    val state: StateFlow<PremiumState>
    fun hasAccess(): Boolean = state.value.entitlement != null
    fun refresh(showOffer: Boolean = false, restore: Boolean = false)
    fun buy(plan: PremiumPlan, launch: (oldPurchaseToken: String?) -> PlayCode)
}

internal enum class PlayCode { OK, USER_CANCELED, ALREADY_OWNED, UNAVAILABLE, DISCONNECTED, OFFLINE, NO_PRODUCT, ERROR }
