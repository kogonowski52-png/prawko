package pl.prawko.app.ui.drivercenter

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import pl.prawko.app.data.drivercenter.driverNotificationsAvailable
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.drivercenter.DriverCategory
import pl.prawko.app.domain.drivercenter.DriverCenterState
import pl.prawko.app.domain.drivercenter.DriverChecklistItem
import pl.prawko.app.domain.drivercenter.DriverExamDraft
import pl.prawko.app.domain.drivercenter.DriverExamKind
import pl.prawko.app.domain.drivercenter.DriverExamValidation
import pl.prawko.app.domain.drivercenter.PlannedDriverExam
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol

@Composable
internal fun DriverExamScreen(
    state: DriverCenterState, now: Instant, model: DriverCenterViewModel, saving: Boolean,
    onBack: () -> Unit, onEdit: () -> Unit, onStudy: ((LicenseCategory) -> Unit)?,
) {
    var removeExam by rememberSaveable { mutableStateOf(false) }
    var checklistEdit by rememberSaveable { mutableStateOf<String?>(null) }
    var checklistDelete by rememberSaveable { mutableStateOf<String?>(null) }
    val exam = state.exam
    if (removeExam) AlertDialog(
        onDismissRequest = { removeExam = false },
        title = { Text("Usunąć zapisany termin?") },
        text = { Text("Usunięcie terminu wyłączy powiadomienia dla tego egzaminu.") },
        confirmButton = {
            TextButton(onClick = { model.write { model.service.deleteExam(); removeExam = false } }, enabled = !saving) { Text("Usuń termin") }
        },
        dismissButton = { TextButton(onClick = { removeExam = false }) { Text("Wróć") } },
    )
    val itemToEdit = state.checklist.firstOrNull { it.id == checklistEdit }
    if (checklistEdit == "new" || itemToEdit != null) {
        ChecklistEditor(itemToEdit, saving, { checklistEdit = null }) { value ->
            model.write {
                if (model.service.saveChecklistItem(itemToEdit?.id, value)) checklistEdit = null
                else model.showError("Wpisz do 120 znaków i użyj wyłącznie notatek organizacyjnych.")
            }
        }
    }
    state.checklist.firstOrNull { it.id == checklistDelete }?.let { item ->
        AlertDialog(
            onDismissRequest = { checklistDelete = null },
            title = { Text("Usunąć zadanie z listy?") },
            text = { Text(item.title) },
            confirmButton = {
                TextButton(onClick = { model.write { model.service.deleteChecklistItem(item.id); checklistDelete = null } }, enabled = !saving) { Text("Usuń zadanie") }
            },
            dismissButton = { TextButton(onClick = { checklistDelete = null }) { Text("Wróć") } },
        )
    }
    DriverCenterLayout("Mój egzamin", "Zapisz termin uzgodniony z WORD i przygotuj się we własnym tempie.", onBack) { _ ->
        item("appointment") {
            ContentCard {
                IconTile(PrawkoSymbol.CLOCK, accent = true)
                if (exam == null) {
                    PrawkoSectionLabel("Brak zapisanego terminu")
                    Text("Gdy WORD potwierdzi termin, dodaj go tutaj ręcznie.")
                    PrawkoPrimaryButton("Dodaj termin", onEdit, Modifier.fillMaxWidth())
                } else {
                    LabelPill("Termin wpisany przez Ciebie")
                    Text(exam.countdown(now), style = MaterialTheme.typography.headlineSmall)
                    Text(exam.formattedDate(), style = MaterialTheme.typography.titleMedium)
                    Text("${exam.details.kind.label} · kategoria ${exam.details.category.label} · ${exam.details.location}")
                    if (exam.details.notes.isNotBlank()) Text(exam.details.notes, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth(), enabled = !saving) { Text("Edytuj termin") }
                    TextButton(onClick = { removeExam = true }, enabled = !saving) { Text("Usuń termin") }
                }
            }
        }
        if (exam != null && now < exam.start) {
            item("revision") {
                ContentCard {
                    PrawkoSectionLabel("Ostatnie powtórki")
                    Text(exam.revisionTip(now))
                    DriverStartStudy(exam, onStudy)
                }
            }
            item("reminders") { DriverRemindersCard(state.remindersEnabled, saving, model) }
        }
        item("checklist-title") {
            ContentCard {
                PrawkoSectionLabel("Lista kontrolna")
                Text("Wskazówki organizacyjne przed egzaminem. Szczegóły sprawdź w swoim WORD.", style = MaterialTheme.typography.bodyMedium)
                if (state.checklist.isNotEmpty()) {
                    val done = state.checklist.count { it.checked }
                    Text("$done z ${state.checklist.size} gotowe", style = MaterialTheme.typography.labelLarge)
                    ProgressTrack(done.toFloat() / state.checklist.size, "$done z ${state.checklist.size} zadań gotowych")
                }
                OutlinedButton(onClick = { checklistEdit = "new" }, enabled = !saving) { Text("Dodaj zadanie") }
            }
        }
        items(state.checklist, key = { it.id }) { item ->
            ContentCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Checkbox(item.checked, onCheckedChange = { checked -> model.write { model.service.setChecklistItem(item.id, checked) } },
                        enabled = !saving, modifier = Modifier.semantics { contentDescription = item.title })
                    Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { checklistEdit = item.id }, enabled = !saving,
                        modifier = Modifier.semantics { contentDescription = "Edytuj zadanie. ${item.title}" }) { Text("Edytuj") }
                    TextButton(onClick = { checklistDelete = item.id }, enabled = !saving,
                        modifier = Modifier.semantics { contentDescription = "Usuń zadanie. ${item.title}" }) { Text("Usuń") }
                }
            }
        }
    }
}

@Composable
private fun ChecklistEditor(item: DriverChecklistItem?, saving: Boolean, onBack: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable(item?.id) { mutableStateOf(item?.title.orEmpty()) }
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text(if (item == null) "Dodaj zadanie" else "Edytuj zadanie") },
        text = {
            OutlinedTextField(text, { text = it.take(120) }, label = { Text("Treść zadania") }, enabled = !saving, singleLine = true)
        },
        confirmButton = { TextButton(onClick = { onSave(text) }, enabled = !saving && text.isNotBlank()) { Text("Zapisz zadanie") } },
        dismissButton = { TextButton(onClick = onBack) { Text("Wróć") } },
    )
}

@Composable
private fun DriverRemindersCard(enabled: Boolean, saving: Boolean, model: DriverCenterViewModel) {
    val context = LocalContext.current
    var available by rememberSaveable { mutableStateOf(driverNotificationsAvailable(context)) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        requested = true
        available = driverNotificationsAvailable(context)
        if (allowed) model.write { model.service.enableReminders(true) }
    }
    LifecycleResumeEffect(context) {
        available = driverNotificationsAvailable(context)
        onPauseOrDispose {}
    }
    ContentCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Przypomnienia", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(enabled, onCheckedChange = { checked ->
                if (checked && needsNotificationPermission(context)) requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else model.write { model.service.enableReminders(checked) }
            }, enabled = !saving, modifier = Modifier.semantics { contentDescription = "Przypomnienia o egzaminie" })
        }
        Text("7 dni, 3 dni, dzień przed egzaminem i w dniu egzaminu. Telefon może dostarczyć powiadomienie z opóźnieniem.", style = MaterialTheme.typography.bodyMedium)
        if ((enabled || requested) && !available) {
            Text("Powiadomienia są wyłączone w ustawieniach telefonu.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = {
                val intent = if (Build.VERSION.SDK_INT >= 26) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                } else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                runCatching { context.startActivity(intent) }.onFailure { model.showError("Otwórz ustawienia powiadomień Zdajko w telefonie.") }
            }) { Text("Ustawienia powiadomień") }
        }
    }
}

private fun needsNotificationPermission(context: Context) = Build.VERSION.SDK_INT >= 33 &&
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

private val DateInput = DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT)
private val TimeInputFormat = DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT)

@Composable
internal fun DriverExamEditor(
    existing: PlannedDriverExam?, activeCategory: LicenseCategory, saving: Boolean, model: DriverCenterViewModel, onBack: () -> Unit,
) {
    val details = existing?.details
    var date by rememberSaveable(existing?.id) { mutableStateOf(details?.date?.format(DateInput).orEmpty()) }
    var time by rememberSaveable(existing?.id) { mutableStateOf(details?.time?.format(TimeInputFormat).orEmpty()) }
    var kind by rememberSaveable(existing?.id) { mutableStateOf(details?.kind ?: DriverExamKind.THEORY) }
    var category by rememberSaveable(existing?.id) { mutableStateOf(details?.category ?: DriverCategory.forLearning(activeCategory)) }
    var location by rememberSaveable(existing?.id) { mutableStateOf(details?.location.orEmpty()) }
    var notes by rememberSaveable(existing?.id) { mutableStateOf(details?.notes.orEmpty()) }
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var validation by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current

    if (picker == "date") DateDialog(parseDate(date), { picker = null }) { date = it.format(DateInput); picker = null }
    if (picker == "time") TimeDialog(parseTime(time), { picker = null }) { time = it.format(TimeInputFormat); picker = null }

    DriverCenterLayout(
        if (existing == null) "Dodaj termin" else "Edytuj termin",
        "Użyj daty i godziny z potwierdzenia WORD. Termin jest zapisany w czasie polskim.", onBack,
        footer = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                validation?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                PrawkoPrimaryButton("Zapisz termin", {
                    focus.clearFocus()
                    val day = parseDate(date)
                    val hour = parseTime(time)
                    if (day == null || hour == null) validation = "Podaj prawidłową datę i godzinę egzaminu."
                    else model.write {
                        val failure = model.service.saveExam(DriverExamDraft(day, hour, kind, category, location, notes))
                        if (failure == null) onBack() else validation = failure.message()
                    }
                }, Modifier.fillMaxWidth(), PrawkoSymbol.CHECK, enabled = !saving)
            }
        },
    ) { _ ->
        item("form") {
            ContentCard {
                PrawkoSectionLabel("Termin egzaminu")
                OutlinedTextField(date, { date = it.take(10); validation = null }, Modifier.fillMaxWidth(), label = { Text("Data egzaminu") },
                    placeholder = { Text("dd.mm.rrrr") }, singleLine = true, enabled = !saving, trailingIcon = {
                        IconButton(onClick = { focus.clearFocus(); picker = "date" }) { PrawkoIcon(PrawkoSymbol.EXAM, contentDescription = "Wybierz datę z kalendarza") }
                    })
                OutlinedTextField(time, { time = it.take(5); validation = null }, Modifier.fillMaxWidth(), label = { Text("Godzina egzaminu") },
                    placeholder = { Text("gg:mm") }, singleLine = true, enabled = !saving, trailingIcon = {
                        IconButton(onClick = { focus.clearFocus(); picker = "time" }) { PrawkoIcon(PrawkoSymbol.CLOCK, contentDescription = "Wybierz godzinę") }
                    })
                DriverCategoryField(category, !saving) { chosen ->
                    category = chosen
                    if (chosen.learningCategory == null) kind = DriverExamKind.PRACTICE
                    validation = null
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DriverExamKind.entries.forEach { choice ->
                        FilterChip(selected = kind == choice, onClick = { kind = choice }, label = { Text(choice.label) },
                            enabled = !saving && (choice == DriverExamKind.PRACTICE || category.learningCategory != null))
                    }
                }
                OutlinedTextField(location, { location = it.take(100); validation = null }, Modifier.fillMaxWidth(),
                    label = { Text("WORD lub miejscowość") }, singleLine = true, enabled = !saving)
                OutlinedTextField(notes, { notes = it.take(500); validation = null }, Modifier.fillMaxWidth(), label = { Text("Notatki · opcjonalne") },
                    supportingText = { Text("Wpisuj tylko informacje organizacyjne, np. miejsce zbiórki.") }, maxLines = 5, enabled = !saving)
            }
        }
    }
}

private fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text.trim(), DateInput) }.getOrNull()
private fun parseTime(text: String): LocalTime? = runCatching { LocalTime.parse(text.trim(), TimeInputFormat) }.getOrNull()

private fun DriverExamValidation.message() = when (this) {
    DriverExamValidation.INVALID_HOUR -> "Ta godzina nie występuje w Polsce w dniu zmiany czasu. Wybierz inną."
    DriverExamValidation.PAST -> "Wybierz przyszły termin."
    DriverExamValidation.LOCATION -> "Wpisz nazwę lub miejscowość WORD."
    DriverExamValidation.NOTES -> "Notatka może mieć do 500 znaków."
    DriverExamValidation.THEORY_UNAVAILABLE -> "Dla tej kategorii wybierz praktykę."
    DriverExamValidation.IDENTIFIER -> "Usuń numery identyfikacyjne z nazwy WORD lub notatki."
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initial: LocalDate?, onDismiss: () -> Unit, onSelect: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
    DatePickerDialog(onDismissRequest = onDismiss, confirmButton = {
        TextButton(onClick = {
            state.selectedDateMillis?.let { onSelect(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
        }, enabled = state.selectedDateMillis != null) { Text("Wybierz datę") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Wróć") } }) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime?, onDismiss: () -> Unit, onSelect: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = initial?.hour ?: 9, initialMinute = initial?.minute ?: 0, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Godzina w Polsce") }, text = { TimeInput(state) },
        confirmButton = { TextButton(onClick = { onSelect(LocalTime.of(state.hour, state.minute)) }) { Text("Wybierz godzinę") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Wróć") } },
    )
}
