package pl.prawko.app.ui.premium

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.prawko.app.data.premium.PremiumServices
import pl.prawko.app.domain.premium.BillingStatus
import pl.prawko.app.domain.premium.PremiumState
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.study.StudyHeader
import pl.prawko.app.ui.theme.PrawkoPalette

internal class PremiumViewModel(private val services: PremiumServices) : ViewModel() {
    val state = services.billing.state
    fun open() = services.billing.refresh(showOffer = true)
    fun restore() = services.billing.refresh(showOffer = true, restore = true)
    fun buy(activity: Activity) = services.billing.buy { services.launch(activity) }
}

@Composable
internal fun PremiumDestination(model: PremiumViewModel, privacyUrl: String, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    LaunchedEffect(model) { model.open() }
    PremiumScreen(
        state = state,
        onBuy = { context.activity()?.let(model::buy) },
        onRestore = model::restore,
        onPrivacy = if (privacyUrl.isBlank()) null else {
            { runCatching { uriHandler.openUri(privacyUrl) } }
        },
        onBack = onBack,
    )
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext !== this) baseContext.activity() else null
    else -> null
}

@Composable
internal fun PremiumScreen(
    state: PremiumState,
    onBuy: () -> Unit,
    onRestore: () -> Unit,
    onPrivacy: (() -> Unit)?,
    onBack: () -> Unit,
) {
    val active = state.entitlement != null
    val notice = state.status.message(active)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 680.dp).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("title") { StudyHeader("Zdajko Premium", onBack) }
            item("offer") {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = PrawkoPalette.Hero,
                    contentColor = Color.White,
                ) {
                    Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconTile(PrawkoSymbol.STAR, accent = true)
                        if (active) {
                            Text("Premium aktywne", style = MaterialTheme.typography.headlineMedium)
                            LabelPill("Dostęp bezterminowy", PrawkoPalette.HeroRaised, PrawkoPalette.Mint)
                        } else {
                            Text("Dostęp bezterminowy", style = MaterialTheme.typography.headlineMedium)
                            Text("Jednorazowy zakup bez subskrypcji", color = PrawkoPalette.HeroMuted)
                            state.formattedPrice?.let {
                                Text(it, color = PrawkoPalette.Mint, style = MaterialTheme.typography.displaySmall)
                            }
                        }
                    }
                }
            }
            item("features") {
                ContentCard {
                    PrawkoSectionLabel("W Premium")
                    Benefit(PrawkoSymbol.LAYERS, "Trening PRO", "Układaj i zapisuj własne zestawy według postępu, typu i punktacji.")
                    Benefit(PrawkoSymbol.PROGRESS, "Statystyki Premium", "Zobacz, jak zmienia się opanowanie pytań i do których błędów warto wrócić.")
                    Benefit(PrawkoSymbol.TARGET, "Własny plan nauki", "Ustaw liczby i proporcje pytań albo zacznij sesję z pytaniami, w których zdarzały się błędy.")
                }
            }
            item("actions") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    notice?.let {
                        Text(
                            it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!active && state.status != BillingStatus.DISABLED) {
                        PrawkoPrimaryButton(
                            "Odblokuj Premium", onBuy, Modifier.fillMaxWidth(),
                            symbol = PrawkoSymbol.STAR, enabled = state.canBuy,
                        )
                    }
                    if (state.status != BillingStatus.DISABLED) {
                        OutlinedButton(
                            onClick = onRestore, enabled = !state.busy && state.status != BillingStatus.PURCHASE_IN_PROGRESS,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Przywróć zakup") }
                    }
                    if (onPrivacy != null) TextButton(onClick = onPrivacy) { Text("Polityka prywatności") }
                }
            }
        }
    }
}

@Composable
private fun Benefit(symbol: PrawkoSymbol, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(symbol, accent = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun BillingStatus.message(active: Boolean): String? = when (this) {
    BillingStatus.DISABLED -> "Zakupy Premium w tej wersji są niedostępne."
    BillingStatus.LOADING -> "Sprawdzam dostępność w Google Play…"
    BillingStatus.OFFLINE -> if (active) "Premium działa offline. Dostęp sprawdzimy po połączeniu." else "Połącz się z internetem i użyj opcji „Przywróć zakup”, aby ponownie sprawdzić dostęp."
    BillingStatus.UNAVAILABLE -> "Płatności są niedostępne w Google Play na tym urządzeniu."
    BillingStatus.DISCONNECTED -> "Utracono połączenie z Google Play. Spróbuj ponownie."
    BillingStatus.NO_PRODUCT -> "Oferta jest obecnie niedostępna w Google Play dla tego konta."
    BillingStatus.VERIFIER_UNAVAILABLE -> "Weryfikacja zakupów chwilowo nie działa. Jeśli zakup już się odbył, użyj opcji „Przywróć zakup” po odzyskaniu połączenia."
    BillingStatus.PENDING -> "Google Play czeka na zakończenie płatności. Premium włączy się po jej potwierdzeniu."
    BillingStatus.VERIFYING -> "Sprawdzam płatność w Google Play…"
    BillingStatus.CANCELED -> "Zakup został anulowany."
    BillingStatus.PURCHASE_IN_PROGRESS -> "Okno zakupu Google Play jest otwarte."
    BillingStatus.RESTORED -> "Przywrócono dostęp Premium."
    BillingStatus.NO_PURCHASE -> "Google Play nie znalazł zakupu na tym koncie."
    BillingStatus.REVOKED -> "Google Play nie potwierdza już dostępu Premium dla tego zakupu."
    BillingStatus.ERROR -> "Wystąpił błąd podczas obsługi zakupu. Spróbuj ponownie."
    BillingStatus.READY -> null
}
