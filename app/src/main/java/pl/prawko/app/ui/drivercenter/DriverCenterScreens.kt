package pl.prawko.app.ui.drivercenter

import android.icu.text.DateFormatSymbols
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import pl.prawko.app.data.drivercenter.DriverCenterService
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverCenterState
import pl.prawko.app.domain.drivercenter.DriverExamKind
import pl.prawko.app.domain.drivercenter.DriverGuidanceEdition
import pl.prawko.app.domain.drivercenter.DriverPortalAction
import pl.prawko.app.domain.drivercenter.DriverSection
import pl.prawko.app.domain.drivercenter.OfficialDriverSource
import pl.prawko.app.domain.drivercenter.PlannedDriverExam
import pl.prawko.app.domain.drivercenter.article
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol

@Composable
internal fun DriverCenterLayout(
    title: String,
    description: String? = null,
    onBack: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: LazyListScope.(wide: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 700.dp && LocalDensity.current.fontScale <= 1.35f
        Column(Modifier.widthIn(max = if (wide) 930.dp else 620.dp).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).testTag("driver-center-list"),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = if (footer == null) 28.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item("heading") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        onBack?.let { back ->
                            IconButton(onClick = back) { PrawkoIcon(PrawkoSymbol.ARROW_LEFT, contentDescription = "Wróć") }
                        }
                        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    }
                    description?.let {
                        Text(it, Modifier.padding(top = 5.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                content(wide)
            }
            if (footer != null) {
                Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp)) { footer() }
            }
        }
    }
}

@Composable
internal fun DriverCenterHome(
    state: DriverCenterState?, now: Instant,
    onSection: (DriverSection) -> Unit,
    onStudy: ((LicenseCategory) -> Unit)?,
) {
    DriverCenterLayout("Centrum kierowcy", "Sprawy urzędowe i przygotowanie do egzaminu.") { wide ->
        state?.exam?.let { exam ->
            item("next-exam") {
                DriverScheduleCard(exam, now, onExam = { onSection(DriverSection.EXAM) }, onStudy = onStudy)
            }
        }
        val groups = DriverSection.entries.chunked(if (wide) 2 else 1)
        groups.forEach { sections ->
            item(sections.first().name) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    sections.forEach { section ->
                        ActionTile(section.title, section.icon(), { onSection(section) }, Modifier.weight(1f), section.description)
                    }
                }
            }
        }
    }
}

private fun DriverSection.icon() = when (this) {
    DriverSection.PKK -> PrawkoSymbol.ARCHIVE
    DriverSection.PKZ -> PrawkoSymbol.LAYERS
    DriverSection.BOOKING -> PrawkoSymbol.EXAM
    DriverSection.DOCUMENT -> PrawkoSymbol.SHIELD
    DriverSection.EXAM -> PrawkoSymbol.CLOCK
    DriverSection.GUIDE -> PrawkoSymbol.BOOK
}

@Composable
internal fun DriverDashboardCard(
    exam: PlannedDriverExam?, now: Instant, onCenter: () -> Unit, onExam: () -> Unit, onStudy: ((LicenseCategory) -> Unit)?,
) {
    if (exam == null) {
        ActionTile("Centrum kierowcy", PrawkoSymbol.ARCHIVE, onCenter, Modifier.fillMaxWidth(), "Terminy egzaminów, PKK i sprawy kierowcy")
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DriverScheduleCard(exam, now, onExam, onStudy)
            ActionTile("Centrum kierowcy", PrawkoSymbol.ARCHIVE, onCenter, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun DriverDashboardShortcut(
    service: DriverCenterService, onCenter: () -> Unit, onExam: () -> Unit, onStudy: (LicenseCategory) -> Unit,
) {
    val nullableState = remember(service) { service.state.catch {} }
    val state by nullableState.collectAsStateWithLifecycle(initialValue = null)
    val now by produceState(service.clock.instant(), service) {
        while (true) {
            value = service.clock.instant()
            delay(30_000)
        }
    }
    DriverDashboardCard(state?.exam, now, onCenter, onExam, onStudy)
}

@Composable
private fun DriverScheduleCard(exam: PlannedDriverExam, now: Instant, onExam: () -> Unit, onStudy: ((LicenseCategory) -> Unit)?) {
    ContentCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(PrawkoSymbol.CLOCK, accent = true)
            Column(Modifier.weight(1f)) {
                Text("Mój egzamin", style = MaterialTheme.typography.titleMedium)
                Text(exam.countdown(now), style = MaterialTheme.typography.headlineSmall)
            }
        }
        Text(exam.formattedDate(), style = MaterialTheme.typography.bodyLarge)
        Text(exam.revisionTip(now), style = MaterialTheme.typography.bodyMedium)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DriverStartStudy(exam, onStudy)
            OutlinedButton(onClick = onExam, modifier = Modifier.fillMaxWidth()) { Text("Otwórz Mój egzamin") }
        }
    }
}

@Composable
internal fun DriverStartStudy(exam: PlannedDriverExam, onStudy: ((LicenseCategory) -> Unit)?) {
    val target = exam.details.category.learningCategory
    if (target != null && onStudy != null) {
        PrawkoPrimaryButton("Rozpocznij naukę", { onStudy(target) }, Modifier.fillMaxWidth(), PrawkoSymbol.BOOK)
    }
}

@Composable
internal fun DriverArticleScreen(section: DriverSection, onBack: () -> Unit, onPortal: (DriverPortalAction) -> Unit) {
    val article = section.article()
    DriverCenterLayout(section.title, article.intro, onBack) { _ ->
        item("portal") {
            PrawkoPrimaryButton(article.action.label, { onPortal(article.action) }, Modifier.fillMaxWidth(), PrawkoSymbol.ARROW_RIGHT)
        }
        item("review-status") { DriverGuidanceStatus() }
        article.blocks.forEach { block ->
            item(block.title) {
                ContentCard {
                    PrawkoSectionLabel(block.title)
                    Text(block.text, style = MaterialTheme.typography.bodyMedium)
                    DriverSourceButton(block.source, onPortal)
                }
            }
        }
        if (section == DriverSection.BOOKING) item("independence") {
            Text("Zdajko to niezależna aplikacja edukacyjna. Rezerwację i potwierdzenie prowadzi wybrany WORD.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun DriverGuidanceStatus() {
    ContentCard {
        PrawkoSectionLabel("Weryfikacja treści urzędowych")
        Text("Opracowano $DriverGuidanceEdition. Aktualność przepisów i procedur wymaga potwierdzenia w podanych źródłach.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun DriverSourceButton(source: OfficialDriverSource, onPortal: (DriverPortalAction) -> Unit) {
    TextButton(onClick = { onPortal(DriverPortalAction(source.label, source)) }) {
        Text(source.label, Modifier.weight(1f, fill = false))
        PrawkoIcon(PrawkoSymbol.ARROW_RIGHT, Modifier.padding(start = 8.dp).size(16.dp))
    }
}

@Composable
internal fun DriverPortalConfirmation(action: DriverPortalAction, onDismiss: () -> Unit, onOpen: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Otworzyć serwis zewnętrzny?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(action.source.label, style = MaterialTheme.typography.titleMedium)
                Text(action.source.uri.host, style = MaterialTheme.typography.bodyMedium)
                Text("Sprawę obsłużysz w przeglądarce. Dane asystenta Zdajko pozostają w telefonie.")
            }
        },
        confirmButton = { TextButton(onClick = onOpen) { Text("Otwórz w przeglądarce") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Wróć") } },
    )
}

@Composable
internal fun DriverCategoryField(category: DriverCategory, enabled: Boolean = true, onChange: (DriverCategory) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { show = true }, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
            Text("Kategoria ${category.label}", Modifier.weight(1f))
            PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, Modifier.size(17.dp))
        }
        DropdownMenu(expanded = show, onDismissRequest = { show = false }) {
            DriverCategory.entries.forEach { choice ->
                DropdownMenuItem(text = { Text(choice.label) }, onClick = { show = false; onChange(choice) })
            }
        }
    }
}

@Composable
internal fun DriverUnavailableScreen(title: String, failed: Boolean, onBack: () -> Unit, onRetry: () -> Unit) {
    DriverCenterLayout(title, onBack = onBack) { _ ->
        item("state") {
            if (failed) {
                ContentCard {
                    Text("Nie udało się odczytać danych z telefonu.")
                    TextButton(onClick = onRetry) { Text("Wczytaj ponownie") }
                }
            } else {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}

private val DriverLocale = Locale.forLanguageTag("pl-PL")
private val DriverMonths = DateFormatSymbols(DriverLocale).getMonths(DateFormatSymbols.FORMAT, DateFormatSymbols.WIDE)
private val DriverTimeFormat = DateTimeFormatter.ofPattern("HH:mm", DriverLocale)

internal fun PlannedDriverExam.formattedDate(): String {
    val date = details.date
    val month = DriverMonths[date.monthValue - 1]
    return "${date.dayOfMonth} $month ${date.year}, ${details.time.format(DriverTimeFormat)} · czas polski"
}

internal fun PlannedDriverExam.countdown(now: Instant): String = when {
    now >= start -> "Termin minął"
    daysRemaining(now) == 0L -> "Dzisiaj"
    daysRemaining(now) == 1L -> "Jutro · 1 dzień"
    else -> "${daysRemaining(now)} dni do egzaminu"
}

internal fun PlannedDriverExam.revisionTip(now: Instant): String = when {
    now >= start -> "W razie kolejnego podejścia możesz zmienić termin i przygotować nową listę zadań."
    details.kind == DriverExamKind.PRACTICE -> "Przećwicz manewry z instruktorem i sprawdź wymagania dla kategorii ${details.category.label}."
    daysRemaining(now) <= 1 -> "Przejrzyj błędy z ostatniej nauki. Potem sprawdź dokument i dojazd."
    daysRemaining(now) <= 3 -> "Rozwiąż próbny egzamin i wróć do zagadnień, w których pojawiają się błędy."
    else -> "Podziel powtórki na krótkie sesje. Przećwicz pytania i rozwiąż próbny egzamin."
}
