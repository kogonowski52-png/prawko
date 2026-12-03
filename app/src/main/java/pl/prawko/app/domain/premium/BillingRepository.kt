package pl.prawko.app.domain.premium

import kotlinx.coroutines.flow.StateFlow

internal const val PremiumProductId = "zdajko_premium_lifetime"
internal const val PremiumPackage = "pl.prawko.app"

internal data class PremiumEntitlement(val tokenHash: String, val issuedAt: Long, val expiresAt: Long) {
    fun validAt(now: Long): Boolean =
        issuedAt in 1..(now + AllowedClockSkew) && expiresAt > now && expiresAt - issuedAt in 1..OfflineAccessSeconds
}

internal const val OfflineAccessSeconds = 7 * 24 * 60 * 60L
internal const val AllowedClockSkew = 5 * 60L

internal enum class BillingStatus {
    DISABLED, LOADING, READY, OFFLINE, UNAVAILABLE, DISCONNECTED, NO_PRODUCT, VERIFIER_UNAVAILABLE,
    PENDING, VERIFYING, CANCELED, PURCHASE_IN_PROGRESS, RESTORED, NO_PURCHASE, REVOKED, ERROR,
}

internal data class PremiumState(
    val entitlement: PremiumEntitlement? = null,
    val formattedPrice: String? = null,
    val status: BillingStatus = BillingStatus.LOADING,
    val busy: Boolean = false,
    val hasStorePurchase: Boolean = false,
    val checkoutAvailable: Boolean = false,
) {
    val canBuy: Boolean
        get() = entitlement == null && !hasStorePurchase && !busy && formattedPrice != null &&
            checkoutAvailable && status != BillingStatus.PURCHASE_IN_PROGRESS
}

internal interface BillingRepository {
    val state: StateFlow<PremiumState>

    fun refresh(showOffer: Boolean = false, restore: Boolean = false)
    fun buy(launch: () -> PlayCode)
}

internal enum class PlayCode { OK, USER_CANCELED, ALREADY_OWNED, UNAVAILABLE, DISCONNECTED, OFFLINE, NO_PRODUCT, ERROR }
