package pl.prawko.app.ui.promo

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import pl.prawko.app.domain.premium.PremiumEntitlement
import pl.prawko.app.domain.promo.PromoAccess
import pl.prawko.app.domain.promo.PromoResult
import pl.prawko.app.domain.promo.PromoLifetimeSource
import pl.prawko.app.domain.promo.PromoState
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol

private const val DaySeconds = 86_400L

@Composable
internal fun PromoSection(promo: PromoAccess) {
    val state by promo.state.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var restoreOpen by rememberSaveable { mutableStateOf(false) }
    var rotateOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)

    LaunchedEffect(state.result) {
        if (state.result == PromoResult.ACTIVATED) code = ""
        if (state.result == PromoResult.RESTORED) restoreOpen = false
    }
    ContentCard(Modifier.testTag("promo-section")) {
        PrawkoSectionLabel("Masz kod promocyjny?")
        Text("Użyj kodu, żeby bezpłatnie odblokować Premium. Dostęp nie wymaga karty płatniczej i nie odnawia się automatycznie.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PromoExpiry(state)
        if (!expanded) {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (state.term == null) "Wpisz kod promocyjny" else "Aktywuj kolejny kod")
            }
        } else {
            OutlinedTextField(
                value = code, onValueChange = { code = it.take(64) }, enabled = !state.busy,
                singleLine = true, label = { Text("Kod promocyjny") }, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            )
            TextButton(
                onClick = { code = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.take(64).orEmpty() },
                enabled = !state.busy,
            ) { Text("Wklej kod") }
            PrawkoPrimaryButton("Aktywuj kod", { promo.redeem(code) }, Modifier.fillMaxWidth(),
                enabled = code.isNotBlank() && !state.busy, symbol = PrawkoSymbol.ARROW_RIGHT)
        }
        if (state.busy) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            Text("Sprawdzam dostęp…", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
        }
        if (!restoreOpen) {
            PromoMessage(state)
        }
        HorizontalDivider()
        TextButton(onClick = { accountOpen = !accountOpen }) { Text("Odzyskiwanie i identyfikator konta") }
        if (accountOpen) {
            Text("Klucz odzyskiwania pozwala przenieść dostęp promocyjny na drugi telefon lub odzyskać go po reinstalacji.",
                style = MaterialTheme.typography.bodyMedium)
            if (state.accountId == null) {
                OutlinedButton(onClick = promo::register, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Utwórz konto promocyjne")
                }
            } else {
                Text("Identyfikator konta promocyjnego", style = MaterialTheme.typography.labelLarge)
                SelectionContainer { Text(requireNotNull(state.accountId), style = MaterialTheme.typography.bodyMedium) }
                TextButton(onClick = { clipboard.setPrimaryClip(ClipData.newPlainText("Identyfikator konta", state.accountId)) }) {
                    Text("Kopiuj identyfikator")
                }
                OutlinedButton(onClick = { if (state.recoverySet) rotateOpen = true else promo.setRecoveryKey() },
                    enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.recoverySet) "Zmień klucz odzyskiwania" else "Utwórz klucz odzyskiwania")
                }
            }
            TextButton(onClick = { restoreOpen = true }, enabled = !state.busy) { Text("Odzyskaj dostęp promocyjny") }
        }
    }

    if (restoreOpen) {
        var key by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!state.busy) restoreOpen = false },
            title = { Text("Odzyskaj dostęp promocyjny") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        key, { key = it.take(64) }, enabled = !state.busy, singleLine = true,
                        label = { Text("Klucz odzyskiwania") }, visualTransformation = PasswordVisualTransformation(),
                    )
                    TextButton(onClick = { key = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.take(64).orEmpty() },
                        enabled = !state.busy) { Text("Wklej klucz") }
                    if (state.busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    PromoMessage(state, onlyRecovery = true)
                }
            },
            confirmButton = { TextButton(onClick = { promo.restore(key) }, enabled = key.trim().length == 43 && !state.busy) { Text("Odzyskaj") } },
            dismissButton = { TextButton(onClick = { restoreOpen = false }, enabled = !state.busy) { Text("Anuluj") } },
        )
    }

    if (rotateOpen) {
        AlertDialog(
            onDismissRequest = { rotateOpen = false },
            title = { Text("Zmień klucz odzyskiwania") },
            text = { Text("Po zmianie dostęp odzyskasz za pomocą nowego klucza. Zapisz go w bezpiecznym miejscu.") },
            confirmButton = { TextButton(onClick = { rotateOpen = false; promo.setRecoveryKey() }) { Text("Zmień klucz") } },
            dismissButton = { TextButton(onClick = { rotateOpen = false }) { Text("Anuluj") } },
        )
    }

    state.recoveryKey?.let { key ->
        AlertDialog(
            onDismissRequest = promo::hideRecoveryKey,
            title = { Text("Twój klucz odzyskiwania") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Zapisz klucz w menedżerze haseł. Osoba, która go zna, może odzyskać dostęp do konta promocyjnego.")
                    SelectionContainer { Text(key, style = MaterialTheme.typography.titleSmall) }
                }
            },
            confirmButton = { TextButton(onClick = promo::hideRecoveryKey) { Text("Gotowe") } },
            dismissButton = {
                TextButton(onClick = {
                    val clip = ClipData.newPlainText("Klucz odzyskiwania Zdajko", key)
                    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                    clipboard.setPrimaryClip(clip)
                    promo.hideRecoveryKey()
                }) { Text("Kopiuj klucz") }
            },
        )
    }
}

@Composable
internal fun PremiumAccessDetails(play: PremiumEntitlement?, promo: PromoState?, onPremium: () -> Unit) {
    ContentCard {
        PrawkoSectionLabel("Twój dostęp Premium")
        if (play == null && promo?.term == null) Text("Wersja darmowa", style = MaterialTheme.typography.titleMedium)
        if (play != null) {
            Text(if (play.lifetime) "Premium – dostęp bezterminowy z Google Play" else "Premium – subskrypcja Google Play",
                style = MaterialTheme.typography.titleMedium)
            play.paidUntil?.let { Text("Ważny do ${promoDate(it)}", style = MaterialTheme.typography.bodyMedium) }
        }
        promo?.let { PromoExpiry(it) }
        if (promo != null) TextButton(onClick = onPremium) { Text(if (promo.term != null) "Aktywuj kolejny kod" else "Przejdź do kodów promocyjnych") }
    }
}

@Composable
private fun PromoExpiry(state: PromoState) {
    val term = state.term
    if (term != null) {
        if (term.lifetime) {
            val label = if (term.lifetimeSource == PromoLifetimeSource.ADMIN) {
                "Premium – dostęp bezterminowy od administratora"
            } else "Premium – dostęp bezterminowy z kodu"
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
        term.timedUntil?.let { end ->
            Text("Premium – dostęp promocyjny", style = MaterialTheme.typography.titleMedium)
            val seconds = end - (state.verifiedNow ?: end)
            val days = (seconds + DaySeconds - 1) / DaySeconds
            val left = when {
                seconds in 1 until DaySeconds -> "pozostało mniej niż 24 godz."
                days == 1L -> "pozostał 1 dzień"
                else -> "pozostało $days dni"
            }
            Text("Ważny do ${promoDate(end)} · $left", style = MaterialTheme.typography.bodyMedium)
            if (!term.lifetime && seconds in 1..3 * DaySeconds) {
                Text("Dostęp promocyjny wkrótce się kończy.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else if (state.needsRefresh) {
        Text("Połącz się z internetem, aby ponownie sprawdzić dostęp promocyjny.", style = MaterialTheme.typography.bodyMedium)
    } else if (state.expired) {
        Text("Dostęp promocyjny wygasł.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PromoMessage(state: PromoState, onlyRecovery: Boolean = false) {
    val success = state.result in setOf(PromoResult.ACTIVATED, PromoResult.RESTORED, PromoResult.RECOVERY_SET)
    val message = when (state.result) {
        PromoResult.ACTIVATED -> if (state.term != null) "Gratulacje! Twój dostęp do Zdajko Premium został aktywowany." else "Ta aktywacja została już rozliczona. Obecnie kod nie zapewnia dostępu."
        PromoResult.INVALID_CODE -> "Nieprawidłowy kod."
        PromoResult.ALREADY_USED -> "Kod został już wykorzystany."
        PromoResult.EXPIRED_CODE -> "Kod stracił ważność."
        PromoResult.LIMIT_REACHED -> "Limit aktywacji został wyczerpany."
        PromoResult.DISABLED_CODE -> "Kod został dezaktywowany."
        PromoResult.NOT_STARTED -> "Promocja jeszcze się nie rozpoczęła."
        PromoResult.ALREADY_ACTIVATED -> "Ten kod został już aktywowany na Twoim koncie."
        PromoResult.ALREADY_LIFETIME -> "Masz już bezterminowy dostęp promocyjny."
        PromoResult.RATE_LIMITED -> "Zbyt wiele prób. Spróbuj ponownie za 15 minut."
        PromoResult.OFFLINE -> "Brak połączenia z internetem."
        PromoResult.UNAVAILABLE, PromoResult.UNAUTHORIZED, PromoResult.REQUEST_CONFLICT -> "Weryfikacja jest teraz niedostępna. Spróbuj ponownie."
        PromoResult.RECOVERY_INVALID -> "Klucz odzyskiwania jest nieprawidłowy."
        PromoResult.RECOVERY_SET -> "Zapisano klucz odzyskiwania."
        PromoResult.RESTORED -> "Przywrócono konto promocyjne."
        PromoResult.ACCOUNT_IN_USE -> "Na tym urządzeniu jest już zabezpieczone konto promocyjne. Użyj klucza na nowym urządzeniu."
        PromoResult.ACCOUNT_NOT_FOUND, PromoResult.OK, PromoResult.IDLE -> null
    }
    if (message != null && (!onlyRecovery || state.result !in setOf(PromoResult.ACTIVATED, PromoResult.ALREADY_ACTIVATED))) {
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
            color = if (success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
    }
}

internal fun promoDate(seconds: Long): String = DateTimeFormatter.ofPattern("dd.MM.uuuu · HH:mm", Locale.forLanguageTag("pl-PL"))
    .withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(seconds))
