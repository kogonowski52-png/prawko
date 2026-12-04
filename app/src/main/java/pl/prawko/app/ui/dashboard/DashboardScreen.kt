package pl.prawko.app.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.prawko.app.R
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.QuestionAvailability
import pl.prawko.app.domain.exam.ExamHistoryItem
import pl.prawko.app.domain.exam.ExamMode
import pl.prawko.app.domain.exam.ExamRules
import pl.prawko.app.domain.study.ExamReadiness
import pl.prawko.app.domain.study.StudyPlan
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.ProgressRing
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoMark
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.components.ScreenTitle
import pl.prawko.app.ui.learning.ReadinessLink
import pl.prawko.app.ui.learning.StudyPlanViewModel
import pl.prawko.app.ui.learning.TodayStudyCard
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.progress.ProgressViewModel
import pl.prawko.app.ui.progress.StudyTotals
import pl.prawko.app.ui.progress.formatAttemptDate
import pl.prawko.app.ui.progress.isScoredAttempt
import pl.prawko.app.ui.progress.outcomeLabel
import pl.prawko.app.ui.signs.RoadSignsShortcut
import pl.prawko.app.ui.theory.TheoryShortcut
import pl.prawko.app.ui.study.StudyCollection
import pl.prawko.app.ui.theme.PrawkoPalette
import pl.prawko.app.ui.theme.PrawkoTheme

@Composable
internal fun DashboardDestination(
    model: ProgressViewModel,
    planModel: StudyPlanViewModel,
    openingStudy: Boolean,
    onToday: () -> Unit,
    onPlan: () -> Unit,
    onReadiness: () -> Unit,
    driverCenter: (@Composable () -> Unit)? = null,
    availability: QuestionAvailability,
    category: LicenseCategory,
    onCategories: (() -> Unit)?,
    onExam: (ExamMode) -> Unit,
    onStudy: (resume: Boolean) -> Unit,
    onCollection: (StudyCollection) -> Unit,
    onProgress: () -> Unit,
    onSettings: () -> Unit,
    onResult: (String) -> Unit,
    onSigns: (() -> Unit)? = null,
    onTheory: (() -> Unit)? = null,
) {
    val progress by model.study.collectAsStateWithLifecycle()
    val history by model.history.collectAsStateWithLifecycle()
    val plan by planModel.plan.collectAsStateWithLifecycle()
    val readiness by planModel.readiness.collectAsStateWithLifecycle()
    val attempts = (history as? ProgressLoad.Ready)?.data.orEmpty()
    val lastAttempt = remember(attempts) { attempts.firstOrNull { it.session.isScoredAttempt() } ?: attempts.firstOrNull() }
    val hasStarted = ((progress as? ProgressLoad.Ready)?.data?.answeredQuestions ?: 0) > 0
    DashboardScreen(
        availability, onExam, { onStudy(hasStarted) }, onProgress,
        progress = progress, lastAttempt = lastAttempt,
        onCollection = onCollection, onSettings = onSettings, onResult = onResult,
        onReload = model::reloadStudy,
        plan = (plan as? ProgressLoad.Ready)?.data,
        readiness = readiness,
        driverCenter = driverCenter,
        openingStudy = openingStudy,
        onToday = onToday,
        onPlan = onPlan,
        onReadiness = onReadiness,
        category = category,
        onCategories = onCategories,
        onSigns = onSigns,
        onTheory = onTheory,
    )
}

@Composable
internal fun DashboardScreen(
    availability: QuestionAvailability,
    onExam: (ExamMode) -> Unit,
    onStudy: () -> Unit,
    onProgress: () -> Unit,
    modifier: Modifier = Modifier,
    progress: ProgressLoad<StudyTotals?> = ProgressLoad.Ready(null),
    lastAttempt: ExamHistoryItem? = null,
    onCollection: (StudyCollection) -> Unit = {},
    onSettings: () -> Unit = {},
    onResult: (String) -> Unit = {},
    onReload: () -> Unit = {},
    driverCenter: (@Composable () -> Unit)? = null,
    plan: StudyPlan? = null,
    readiness: ProgressLoad<ExamReadiness?>? = null,
    openingStudy: Boolean = false,
    onToday: () -> Unit = {},
    onPlan: () -> Unit = {},
    onReadiness: () -> Unit = {},
    category: LicenseCategory = LicenseCategory.B,
    onCategories: (() -> Unit)? = null,
    onSigns: (() -> Unit)? = null,
    onTheory: (() -> Unit)? = null,
) {
    val totals = (progress as? ProgressLoad.Ready)?.data
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 740.dp && LocalDensity.current.fontScale <= 1.3f
        val pairs = maxWidth >= 342.dp && LocalDensity.current.fontScale <= 1.45f
        LazyColumn(
            Modifier.widthIn(max = if (wide) 1_060.dp else 640.dp).fillMaxWidth().testTag("dashboard"),
            contentPadding = PaddingValues(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(17.dp),
        ) {
            item("brand") { DashboardHeader(category, onCategories, onSettings) }
            item("welcome") { ScreenTitle("Cześć!", description = "Wybierz, co chcesz dziś przećwiczyć.") }
            if (driverCenter != null) item("driver-center") { driverCenter() }
            if (onTheory != null) item("theory-course") { TheoryShortcut(onTheory) }
            if (wide) {
                item("overview") {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Column(Modifier.weight(1.13f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (plan != null) TodayStudyCard(plan, openingStudy, onToday, onPlan = onPlan)
                            else StudyOverview(progress, availability, onStudy, onReload)
                            DashboardRecap(totals, lastAttempt, onProgress, onResult, onStudy.takeIf { plan != null })
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            QuickActions(totals, pairs = true, onExam, onCollection)
                            readiness?.let { ReadinessLink(it, onReadiness) }
                        }
                    }
                }
                if (onSigns != null) item("roadSigns") { RoadSignsShortcut(onSigns) }
            } else {
                item("study") {
                    if (plan != null) TodayStudyCard(plan, openingStudy, onToday, onPlan = onPlan)
                    else StudyOverview(progress, availability, onStudy, onReload)
                }
                item("shortcuts") { QuickActions(totals, pairs, onExam, onCollection) }
                if (onSigns != null) item("roadSigns") { RoadSignsShortcut(onSigns) }
                if (readiness != null) item("readiness") { ReadinessLink(readiness, onReadiness) }
                item("recap") { DashboardRecap(totals, lastAttempt, onProgress, onResult, onStudy.takeIf { plan != null }) }
            }
        }
    }
}

@Composable
private fun DashboardHeader(category: LicenseCategory, onCategories: (() -> Unit)?, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PrawkoMark(Modifier.size(42.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.brand_name), style = MaterialTheme.typography.titleLarge)
            val label = "Kategoria ${category.name}"
            if (onCategories == null) {
                Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            } else {
                TextButton(onClick = onCategories, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(label, Modifier.padding(end = 4.dp), style = MaterialTheme.typography.labelLarge)
                    PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, Modifier.size(16.dp))
                }
            }
        }
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            IconButton(onClick = onSettings) { PrawkoIcon(PrawkoSymbol.SETTINGS, contentDescription = "Otwórz ustawienia") }
        }
    }
}

@Composable
private fun StudyOverview(
    progress: ProgressLoad<StudyTotals?>,
    availability: QuestionAvailability,
    onStudy: () -> Unit,
    onReload: () -> Unit,
) {
    val totals = (progress as? ProgressLoad.Ready)?.data
    val percentage = totals?.completionPercentage
    val hasStarted = (totals?.answeredQuestions ?: 0) > 0
    val showRing = LocalDensity.current.fontScale <= 1.4f
    Surface(color = PrawkoPalette.Hero, contentColor = Color.White, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Twój postęp w nauce", color = PrawkoPalette.HeroMuted, style = MaterialTheme.typography.labelLarge)
                    if (totals != null && percentage != null) {
                        Text(
                            "${totals.answeredQuestions} z ${totals.totalQuestions}",
                            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                        )
                        Text(
                            if (hasStarted) "przerobionych pytań" else "Zacznij od pierwszej odpowiedzi.",
                            color = PrawkoPalette.HeroMuted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!showRing) Text("$percentage% ukończenia", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Text(
                            when (progress) {
                                ProgressLoad.Loading -> "Wczytywanie postępu…"
                                ProgressLoad.Failed -> "Postęp chwilowo niedostępny"
                                is ProgressLoad.Ready -> if (availability == QuestionAvailability.AVAILABLE) "Katalog gotowy do nauki"
                                else "Katalog pytań niedostępny"
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
                if (percentage != null && showRing) {
                    ProgressRing(
                        percentage / 100f, PrawkoPalette.Mint, PrawkoPalette.HeroRaised, Modifier.size(66.dp),
                    ) {
                        Text("$percentage%", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                    }
                }
            }
            if (totals != null && percentage != null) {
                ProgressTrack(
                    totals.answeredQuestions.toFloat() / totals.totalQuestions,
                    "$percentage procent katalogu",
                    color = PrawkoPalette.Mint, track = PrawkoPalette.HeroRaised,
                )
            }
            val retry = progress == ProgressLoad.Failed
            Button(
                onClick = if (retry) onReload else onStudy,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(containerColor = PrawkoPalette.Mint, contentColor = PrawkoPalette.Hero),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    if (retry) "Spróbuj ponownie" else if (hasStarted) "Kontynuuj naukę" else "Rozpocznij naukę",
                    Modifier.weight(1f),
                )
                PrawkoIcon(PrawkoSymbol.ARROW_RIGHT, Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun QuickActions(
    totals: StudyTotals?,
    pairs: Boolean,
    onExam: (ExamMode) -> Unit,
    onCollection: (StudyCollection) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        PrawkoSectionLabel("Szybkie akcje")
        ShortcutRow(pairs, first = { tile ->
            ActionTile("Egzamin WORD", PrawkoSymbol.CLOCK, { onExam(ExamMode.WORD) }, tile, "32 pytania · 25 min", accent = true)
        }, second = { tile ->
            ActionTile("Szybki egzamin", PrawkoSymbol.BOLT, { onExam(ExamMode.QUICK) }, tile, "We własnym tempie")
        })
        ShortcutRow(pairs, first = { tile ->
            ActionTile("Powtórz błędy", PrawkoSymbol.REPLAY, { onCollection(StudyCollection.MISTAKES) }, tile, totals?.let { "${it.mistakes} do powtórki" })
        }, second = { tile ->
            ActionTile("Ulubione pytania", PrawkoSymbol.STAR, { onCollection(StudyCollection.FAVORITES) }, tile, totals?.let { "${it.favorites} zapisanych" }, accent = true)
        })
    }
}

@Composable
private fun ShortcutRow(pairs: Boolean, first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (pairs) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
        }
    } else {
        first(Modifier.fillMaxWidth())
        second(Modifier.fillMaxWidth())
    }
}

@Composable
private fun DashboardRecap(
    totals: StudyTotals?,
    lastAttempt: ExamHistoryItem?,
    onProgress: () -> Unit,
    onResult: (String) -> Unit,
    onStudy: (() -> Unit)?,
) {
    ContentCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(PrawkoSymbol.PROGRESS, accent = true)
            Column(Modifier.weight(1f)) {
                Text("Podsumowanie", style = MaterialTheme.typography.titleMedium)
                val accuracy = totals?.accuracyPercentage
                Text(
                    accuracy?.let { "Skuteczność nauki · $it%" } ?: "Skuteczność pojawi się po pierwszej odpowiedzi.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (onStudy != null && totals != null && totals.totalQuestions > 0) {
            Text("Przerobiono ${totals.answeredQuestions} z ${totals.totalQuestions} pytań", style = MaterialTheme.typography.bodyMedium)
            ProgressTrack(totals.answeredQuestions.toFloat() / totals.totalQuestions, "Postęp w całym katalogu")
            TextButton(onClick = onStudy, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(if (totals.answeredQuestions > 0) "Kontynuuj naukę" else "Wybierz zestaw pytań")
            }
        }
        lastAttempt?.let { attempt ->
            val session = attempt.session
            val scored = session.isScoredAttempt()
            val date = remember(attempt.completedAtEpochMillis) { formatAttemptDate(attempt.completedAtEpochMillis) }
            Surface(
                onClick = { onResult(session.id) },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (scored) "Ostatni wynik egzaminu" else "Ostatni egzamin", style = MaterialTheme.typography.titleSmall)
                        Text("${session.outcomeLabel()} · $date", style = MaterialTheme.typography.bodySmall)
                    }
                    if (scored) LabelPill("${session.score}/${ExamRules.MAX_SCORE}")
                    PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, Modifier.size(17.dp))
                }
            }
        }
        TextButton(onClick = onProgress, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text("Zobacz pełne statystyki", Modifier.padding(end = 8.dp))
            PrawkoIcon(PrawkoSymbol.ARROW_RIGHT, Modifier.size(17.dp))
        }
    }
}

@Preview(name = "Start — telefon", showBackground = true, widthDp = 360, heightDp = 856)
@Preview(name = "Start — tablet", showBackground = true, widthDp = 900, heightDp = 820, uiMode = 0x20)
@Composable
private fun DashboardPreview() {
    PrawkoTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            DashboardScreen(QuestionAvailability.UNAVAILABLE, {}, {}, {})
        }
    }
}
