package pl.prawko.app.data.premium

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.edit
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pl.prawko.app.domain.premium.BillingRepository
import pl.prawko.app.data.promo.createPromoRepository
import pl.prawko.app.domain.premium.BillingStatus
import pl.prawko.app.domain.premium.PlayCode
import pl.prawko.app.domain.premium.PremiumEntitlement
import pl.prawko.app.domain.premium.PremiumPlan
import pl.prawko.app.domain.premium.PremiumPrice
import pl.prawko.app.domain.premium.PremiumState
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.PrawkoSectionLabel

internal fun createPremiumServices(context: Context, scope: CoroutineScope): PremiumServices {
    val simulator = QaPremiumSimulator(context, scope)
    val promo = createPromoRepository(context, PremiumDevice(context), scope)
    return PremiumServices(simulator, { _, _, _ -> PlayCode.UNAVAILABLE }, { QaPremiumControls(simulator) }, promo)
}

private class QaPremiumSimulator(context: Context, scope: CoroutineScope) : BillingRepository {
    private val preferences = context.getSharedPreferences("zdajko-qa-simulated-premium", Context.MODE_PRIVATE)
    private var verification = BillingStatus.READY
    private var plan = PremiumPlan.entries.find { it.name == preferences.getString("plan", null) }
    private var until = preferences.getLong("until", 0)
    private val prices = mapOf(
        PremiumPlan.WEEK to PremiumPrice("9,99 zł", 9_990_000L, "PLN"),
        PremiumPlan.MONTH to PremiumPrice("19,99 zł", 19_990_000L, "PLN"),
        PremiumPlan.QUARTER to PremiumPrice("39,99 zł", 39_990_000L, "PLN"),
    )
    private val _state = MutableStateFlow(snapshot())
    override val state = _state.asStateFlow()

    init {
        scope.launch {
            while (true) {
                delay(1_000)
                _state.value = snapshot()
            }
        }
    }

    override fun hasAccess() = state.value.entitlement?.validAt(Instant.now().epochSecond) == true

    override fun refresh(showOffer: Boolean, restore: Boolean) {
        if (restore && verification != BillingStatus.PENDING) verification = if (hasAccess()) BillingStatus.RESTORED else BillingStatus.NO_PURCHASE
        _state.value = snapshot()
    }

    override fun buy(plan: PremiumPlan, launch: (String?) -> PlayCode) {
        if (state.value.canBuy(plan)) activate(plan, extending = true)
    }

    fun activate(selected: PremiumPlan, extending: Boolean = false) {
        val now = Instant.now().epochSecond
        val base = Instant.ofEpochSecond(if (extending) maxOf(now, until) else now).atOffset(ZoneOffset.UTC)
        until = when (selected) {
            PremiumPlan.WEEK -> base.plusWeeks(1)
            PremiumPlan.MONTH -> base.plusMonths(1)
            PremiumPlan.QUARTER -> base.plusMonths(3)
        }.toEpochSecond()
        plan = selected
        store(BillingStatus.READY)
    }

    fun simulate(status: BillingStatus, removeAccess: Boolean = false) {
        if (removeAccess) {
            plan = null
            until = 0
        }
        store(status)
    }

    private fun store(status: BillingStatus) {
        verification = status
        preferences.edit {
            putString("plan", plan?.name)
            putLong("until", until)
        }
        _state.value = snapshot()
    }

    private fun snapshot(): PremiumState {
        val now = Instant.now().epochSecond
        val entitlement = plan?.takeIf { until > now }?.let { PremiumEntitlement("QA", now, until, it, paidUntil = until) }
        return PremiumState(
            entitlement = entitlement, prices = prices,
            status = if (plan != null && entitlement == null) BillingStatus.EXPIRED else verification,
            verifiedNow = now, pending = verification == BillingStatus.PENDING, checkoutAvailable = true, testPrices = true,
        )
    }
}

@Composable
private fun QaPremiumControls(simulator: QaPremiumSimulator) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    ContentCard {
        PrawkoSectionLabel("Symulator Premium QA")
        Text("Akcje testowe bez płatności i bez Google Play.")
        if (!expanded) {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text("Otwórz panel testowy") }
        } else {
            for (plan in PremiumPlan.entries) {
                OutlinedButton(onClick = { simulator.activate(plan) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Aktywuj Premium na ${plan.purchaseLabel}")
                }
            }
            OutlinedButton(onClick = { simulator.simulate(BillingStatus.EXPIRED, true) }, modifier = Modifier.fillMaxWidth()) { Text("Symuluj wygaśnięcie") }
            OutlinedButton(onClick = { simulator.simulate(BillingStatus.PENDING) }, modifier = Modifier.fillMaxWidth()) { Text("Symuluj oczekującą płatność") }
            OutlinedButton(onClick = { simulator.simulate(BillingStatus.CANCELED) }, modifier = Modifier.fillMaxWidth()) { Text("Symuluj anulowanie") }
            OutlinedButton(onClick = { simulator.simulate(BillingStatus.REVOKED, true) }, modifier = Modifier.fillMaxWidth()) { Text("Symuluj cofnięcie dostępu") }
            OutlinedButton(onClick = { simulator.simulate(BillingStatus.READY, true) }, modifier = Modifier.fillMaxWidth()) { Text("Wyłącz Premium") }
        }
    }
}
