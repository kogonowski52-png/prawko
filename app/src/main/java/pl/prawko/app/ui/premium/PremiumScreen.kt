package pl.prawko.app.ui.premium

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.math.BigInteger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import pl.prawko.app.data.premium.PremiumServices
import pl.prawko.app.domain.premium.BillingStatus
import pl.prawko.app.domain.premium.PremiumPlan
import pl.prawko.app.domain.premium.PremiumPrice
import pl.prawko.app.domain.premium.PremiumState
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.study.StudyHeader
import pl.prawko.app.ui.promo.PromoSection
import pl.prawko.app.domain.promo.PromoAccess
import pl.prawko.app.ui.theme.PrawkoPalette

internal class PremiumViewModel(private val services: PremiumServices) : ViewModel() {
    val state = services.billing.state
    val qaControls = services.qaControls
    val promo = services.promo
    fun open() = services.billing.refresh(showOffer = true)
    fun restore() = services.billing.refresh(showOffer = true, restore = true)
    fun buy(activity: Activity, plan: PremiumPlan) = services.billing.buy(plan) { old -> services.launch(activity, plan, old) }
}

@Composable
internal fun PremiumDestination(model: PremiumViewModel, privacyUrl: String, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    LaunchedEffect(model) { model.open() }
    PremiumScreen(
        state = state,
        onBuy = { plan -> context.activity()?.let { model.buy(it, plan) } },
        onRestore = model::restore,
        onPrivacy = if (privacyUrl.isBlank()) null else { { runCatching { uriHandler.openUri(privacyUrl) }.isSuccess } },
        qaControls = model.qaControls,
        promo = model.promo,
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
    onBuy: (PremiumPlan) -> Unit,
    onRestore: () -> Unit,
    onPrivacy: (() -> Boolean)?,
    onBack: () -> Unit,
    qaControls: (@Composable () -> Unit)? = null,
    promo: PromoAccess? = null,
) {
    val active = state.entitlement
    val promoTerm = promo?.state?.collectAsStateWithLifecycle()?.value?.term
    var chosen by rememberSaveable { mutableStateOf(PremiumPlan.MONTH) }
    var information by rememberSaveable { mutableStateOf<PremiumInformation?>(null) }
    val selected = chosen.takeIf { it in state.prices } ?: state.prices.keys.firstOrNull() ?: chosen
    val compareQuarter = !state.testPrices && isQuarterBetterValue(state.prices)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 680.dp).fillMaxWidth().testTag("premium-offer").selectableGroup(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("title") { StudyHeader("Zdajko Premium", onBack) }
            item("overview") {
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = PrawkoPalette.Hero, contentColor = Color.White) {
                    Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconTile(PrawkoSymbol.STAR, accent = true)
                        Text(if (active != null || promoTerm != null) "Premium aktywne" else "Przygotuj się do egzaminu bez ograniczeń",
                            style = MaterialTheme.typography.headlineSmall)
                        if (active?.lifetime == true) LabelPill("Dostęp bezterminowy", PrawkoPalette.HeroRaised, PrawkoPalette.Mint)
                        active?.paidUntil?.let { end ->
                            Text(requireNotNull(active.plan).duration, color = PrawkoPalette.Mint)
                            Text("Wygasa ${formatDate(end)}", color = PrawkoPalette.HeroMuted)
                            Text(remainingTime(end - state.verifiedNow), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            if (promo != null) item("promo") { PromoSection(promo) }
            if (active?.lifetime != true) {
                item("prices-label") {
                    PrawkoSectionLabel(if (state.testPrices) "Pakiety · ceny testowe QA" else "Wybierz okres dostępu")
                }
                items(PremiumPlan.entries, key = { it.id }) { plan ->
                    PlanCard(plan, state.prices[plan], plan == selected, compareQuarter && plan == PremiumPlan.QUARTER) { chosen = plan }
                }
                item("checkout") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Płatność jednorazowa za wybrany okres. Brak automatycznego odnawiania.", style = MaterialTheme.typography.bodyMedium)
                        active?.extendAfter?.takeIf { it > state.verifiedNow }?.let {
                            Text("Google Play pozwoli przedłużyć dostęp od ${formatDate(it)}.", style = MaterialTheme.typography.bodyMedium)
                        }
                        PrawkoPrimaryButton(
                            if (active != null) "Przedłuż dostęp na ${selected.purchaseLabel}" else "Kup dostęp na ${selected.purchaseLabel}",
                            { onBuy(selected) }, Modifier.fillMaxWidth(), symbol = PrawkoSymbol.ARROW_RIGHT, enabled = state.canBuy(selected),
                        )
                    }
                }
            }
            item("status") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.status.message(active != null)?.let {
                        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(onClick = onRestore, enabled = !state.busy && state.status !in setOf(BillingStatus.DISABLED, BillingStatus.PURCHASE_IN_PROGRESS),
                        modifier = Modifier.fillMaxWidth()) { Text("Przywróć zakup") }
                }
            }
            item("benefits") {
                ContentCard {
                    PrawkoSectionLabel("W ramach każdego pakietu")
                    Benefit(PrawkoSymbol.EXAM, "Wszystkie pytania i egzaminy WORD bez ograniczeń", "Nauka, powtórki błędów i historia wyników.")
                    Benefit(PrawkoSymbol.BOOK, "Znaki drogowe i kurs teorii", "Wyjaśnienia odpowiedzi i lektor pytań.")
                    Benefit(PrawkoSymbol.PROGRESS, "Statystyki, trening PRO i własny plan", "Dopasuj naukę do swojego postępu.")
                    Benefit(PrawkoSymbol.DOWNLOAD, "Multimedia offline", "Materiały do pytań możesz pobrać na telefon.")
                }
            }
            item("information") {
                Column {
                    TextButton(onClick = { information = PremiumInformation.TERMS }) { Text("Zasady korzystania") }
                    TextButton(onClick = { if (onPrivacy?.invoke() != true) information = PremiumInformation.PRIVACY }) { Text("Polityka prywatności") }
                    TextButton(onClick = { information = PremiumInformation.HELP }) { Text("Pomoc") }
                }
            }
            if (qaControls != null) item("qa-controls") { qaControls() }
        }
    }
    information?.let { text ->
        AlertDialog(onDismissRequest = { information = null }, title = { Text(text.title) },
            text = { Text(text.body, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { information = null }) { Text("Zamknij") } })
    }
}

@Composable
private fun PlanCard(plan: PremiumPlan, price: PremiumPrice?, selected: Boolean, bestValue: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = if (selected) colors.secondaryContainer else colors.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant)) {
        Column(Modifier.selectable(selected, enabled = price != null, role = Role.RadioButton, onClick = onSelect).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(plan.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                RadioButton(selected, onClick = null, enabled = price != null)
            }
            if (bestValue) LabelPill("Najniższy koszt miesięczny")
            Text(price?.formatted ?: "Cena niedostępna", style = MaterialTheme.typography.headlineSmall, color = colors.primary)
            Text(plan.duration, style = MaterialTheme.typography.bodyMedium)
            Text("Pełna baza pytań", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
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

internal fun isQuarterBetterValue(prices: Map<PremiumPlan, PremiumPrice>): Boolean {
    val week = prices[PremiumPlan.WEEK] ?: return false
    val month = prices[PremiumPlan.MONTH] ?: return false
    val quarter = prices[PremiumPlan.QUARTER] ?: return false
    if (week.currency != month.currency || quarter.currency != month.currency) return false
    // Four weeks is the shortest calendar month. Show the label only when the comparison holds for that month too.
    val cost = BigInteger.valueOf(quarter.micros)
    return cost < BigInteger.valueOf(month.micros) * BigInteger.valueOf(3) &&
        cost < BigInteger.valueOf(week.micros) * BigInteger.valueOf(12)
}

private fun formatDate(epoch: Long) = DateTimeFormatter.ofPattern("dd.MM.uuuu · HH:mm", Locale.forLanguageTag("pl-PL"))
    .withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(epoch))

private fun remainingTime(seconds: Long) = when {
    seconds == 86_400L -> "Pozostał 1 dzień"
    seconds >= 86_400 -> "Pozostało ${(seconds + 86_399) / 86_400} dni"
    seconds >= 3_600 -> "Pozostało ${(seconds + 3_599) / 3_600} godz."
    else -> "Pozostało ${((seconds + 59) / 60).coerceAtLeast(1)} min"
}

private enum class PremiumInformation(val title: String, val body: String) {
    TERMS("Zasady korzystania", "Dwie bezpłatne próby WORD obowiązują łącznie dla wszystkich kategorii. Próba jest naliczana po zapisaniu pierwszej odpowiedzi. Pakiet Premium obowiązuje przez opłacony okres i nie odnawia się samoczynnie. Historia i postęp pozostają na urządzeniu po wygaśnięciu dostępu."),
    PRIVACY("Polityka prywatności", "Wyniki i ustawienia są przechowywane lokalnie. Płatność obsługuje Google Play. Weryfikator korzysta z tokenu zakupu i losowego identyfikatora instalacji. Pełna polityka wydawcy jest dostępna na stronie aplikacji w Google Play."),
    HELP("Pomoc", "Aby odzyskać aktywny pakiet, użyj tego samego konta Google Play i wybierz „Przywróć zakup”. W przypadku zakupu oczekującego sprawdź płatność w Google Play. Po ponownym uruchomieniu telefonu może być potrzebne połączenie do ponownej weryfikacji."),
}

private fun BillingStatus.message(active: Boolean): String? = when (this) {
    BillingStatus.DISABLED -> "Zakupy Premium w tej wersji są niedostępne."
    BillingStatus.LOADING -> "Sprawdzam dostępność w Google Play…"
    BillingStatus.OFFLINE -> if (active) "Premium działa offline w granicach ostatniego potwierdzenia." else "Połącz się z internetem, aby sprawdzić dostęp."
    BillingStatus.UNAVAILABLE -> "Zakupy Google Play są niedostępne na tym urządzeniu."
    BillingStatus.DISCONNECTED -> "Utracono połączenie z Google Play. Spróbuj ponownie."
    BillingStatus.NO_PRODUCT -> "Brak dostępnych pakietów Google Play dla tego konta."
    BillingStatus.VERIFIER_UNAVAILABLE -> "Weryfikacja zakupów chwilowo nie działa. Po odzyskaniu połączenia wybierz „Przywróć zakup”."
    BillingStatus.PENDING -> "Google Play czeka na zakończenie płatności."
    BillingStatus.VERIFYING -> "Sprawdzam płatność w Google Play…"
    BillingStatus.CANCELED -> "Zakup został anulowany."
    BillingStatus.PURCHASE_IN_PROGRESS -> "Okno zakupu Google Play jest otwarte."
    BillingStatus.RESTORED -> "Przywrócono dostęp Premium."
    BillingStatus.NO_PURCHASE -> "Google Play nie znalazł aktywnego zakupu na tym koncie."
    BillingStatus.REVOKED -> "Google Play cofnął uprawnienie do zakupu."
    BillingStatus.EXPIRED -> "Opłacony okres się zakończył. Twój postęp jest zapisany."
    BillingStatus.RECHECK_REQUIRED -> "Połącz się z internetem, aby ponownie potwierdzić dostęp."
    BillingStatus.ERROR -> "Wystąpił błąd podczas obsługi zakupu. Spróbuj ponownie."
    BillingStatus.READY -> null
}
