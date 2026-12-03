package pl.prawko.app.ui.learning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.study.DayMillis
import pl.prawko.app.domain.study.PlannedDay
import pl.prawko.app.domain.study.ReviewInsights
import pl.prawko.app.domain.study.ReviewStatus
import pl.prawko.app.domain.study.ReviewTypeTotals
import pl.prawko.app.domain.study.StudyGoal
import pl.prawko.app.domain.study.StudyPlan
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.ProgressRing
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.study.StudyHeader
import pl.prawko.app.ui.study.questionCount
import pl.prawko.app.ui.theme.PrawkoPalette
import pl.prawko.app.ui.theme.PrawkoTheme

@Composable
internal fun StudyPlanScreen(
    state: ProgressLoad<StudyPlan?>,
    goal: StudyGoal,
    onGoal: (StudyGoal) -> Unit,
    onToday: () -> Unit,
    onSession: (String) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    opening: Boolean,
    customGoal: Int? = null,
    onPersonalize: (() -> Unit)? = null,
) {
    val plan = (state as? ProgressLoad.Ready)?.data
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 740.dp && LocalDensity.current.fontScale <= 1.35f
        LazyColumn(
            Modifier.widthIn(max = 920.dp).fillMaxWidth().testTag("study-plan"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("title") { StudyHeader("Mój plan nauki", onBack) }
            if (plan == null) {
                when (state) {
                    ProgressLoad.Loading -> item { LearningLoading() }
                    ProgressLoad.Failed -> item { LearningMessage("Nie udało się odczytać planu.", onRetry) }
                    is ProgressLoad.Ready -> item { LearningMessage("Plan pojawi się po wczytaniu katalogu pytań.") }
                }
            } else {
                item("day") {
                    if (wide) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            TodayStudyCard(plan, opening, onToday, Modifier.weight(1.2f))
                            GoalCard(goal, plan.daily.session != null, onGoal, Modifier.weight(1f), customGoal)
                        }
                    } else TodayStudyCard(plan, opening, onToday)
                }
                if (!wide) item("goal") { GoalCard(goal, plan.daily.session != null, onGoal, customGoal = customGoal) }
                if (onPersonalize != null) item("personalize") {
                    ActionTile(
                        "Własny plan nauki", PrawkoSymbol.TARGET, onPersonalize, Modifier.fillMaxWidth(),
                        "Cel, udział nowych pytań i powtórka błędów · Premium",
                    )
                }
                plan.earlierSession?.let { old ->
                    item("earlier") {
                        ContentCard {
                            Text("Poprzednia sesja", style = MaterialTheme.typography.titleMedium)
                            Text("${formatStudyDay(old.day)} · ${old.solved} z ${old.total} rozwiązanych", style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { onSession(old.id) }) { Text("Dokończ poprzednią sesję") }
                        }
                    }
                }
                item("week") {
                    PrawkoSectionLabel("Plan na 7 dni")
                    Text(
                        "Terminy i liczba pytań dostosowują się do Twoich odpowiedzi.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                items(plan.days, key = PlannedDay::day) { day ->
                    PlanDayRow(day, plan.today, onSession)
                }
                item("classes") { ReviewStatusCounts(plan.insights) }
            }
        }
    }
}

@Composable
internal fun TodayStudyCard(
    plan: StudyPlan,
    opening: Boolean,
    onToday: () -> Unit,
    modifier: Modifier = Modifier,
    onPlan: (() -> Unit)? = null,
) {
    val daily = plan.daily
    val planButton = when {
        opening -> "Otwieranie sesji…"
        daily.session?.completed == true -> "Zobacz podsumowanie"
        daily.session != null -> "Wznów dzisiejszą naukę"
        else -> "Rozpocznij naukę"
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = PrawkoPalette.Hero,
        contentColor = Color.White,
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Twoja nauka na dziś", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (daily.planned > 0) {
                        Text(
                            "${daily.solved} z ${daily.planned}",
                            style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                        )
                        Text("rozwiązanych dzisiaj", color = PrawkoPalette.HeroMuted, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text("Dzisiejsza kolejka jest pusta", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Do powtórki w katalogu · ${questionCount(plan.insights.count(ReviewStatus.DUE))}",
                        color = PrawkoPalette.HeroMuted, style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (daily.planned > 0 && LocalDensity.current.fontScale <= 1.35f) {
                    val completion = daily.solved.toFloat() / daily.planned
                    ProgressRing(completion, PrawkoPalette.Mint, PrawkoPalette.HeroRaised, Modifier.size(60.dp)) {
                        Text("${(100 * completion).toInt()}%", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                    }
                }
            }
            if (daily.planned > 0) {
                Button(
                    onClick = onToday,
                    enabled = !opening,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(containerColor = PrawkoPalette.Mint, contentColor = PrawkoPalette.Hero),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(planButton, Modifier.weight(1f))
                    PrawkoIcon(PrawkoSymbol.ARROW_RIGHT, Modifier.size(18.dp))
                }
            } else Text("Wróć, gdy nadejdzie termin kolejnej powtórki.", color = PrawkoPalette.HeroMuted, style = MaterialTheme.typography.bodySmall)
            if (onPlan != null) {
                TextButton(onClick = onPlan, colors = ButtonDefaults.textButtonColors(contentColor = PrawkoPalette.Mint), contentPadding = PaddingValues(0.dp)) {
                    Text("Mój plan nauki")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalCard(
    goal: StudyGoal,
    active: Boolean,
    onGoal: (StudyGoal) -> Unit,
    modifier: Modifier = Modifier,
    customGoal: Int? = null,
) {
    ContentCard(modifier) {
        PrawkoSectionLabel("Dzienny cel")
        if (customGoal != null) {
            Text("Twój cel · ${questionCount(customGoal)}", style = MaterialTheme.typography.titleMedium)
            if (active) Text("Zmiany obowiązują od następnej dziennej sesji.", style = MaterialTheme.typography.bodyMedium)
            return@ContentCard
        }
        Text(if (active) "Nowy cel zacznie obowiązywać od następnej sesji." else "Wybierz liczbę pytań na jedną sesję.", style = MaterialTheme.typography.bodyMedium)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudyGoal.entries.forEach { option ->
                FilterChip(
                    selected = option == goal,
                    onClick = { onGoal(option) },
                    label = { Text("${option.questionCount} pytań") },
                    leadingIcon = if (option == goal) {
                        { PrawkoIcon(PrawkoSymbol.CHECK, Modifier.size(16.dp)) }
                    } else null,
                )
            }
        }
    }
}

@Composable
private fun PlanDayRow(day: PlannedDay, today: Long, onSession: (String) -> Unit) {
    val session = day.session
    val label = when {
        session?.completed == true -> "Ukończono · ${questionCount(day.solved)}"
        session != null -> "${day.solved} z ${day.planned} rozwiązanych · ${day.pendingReviews} powtórek w kolejce"
        day.day < today -> "Bez sesji"
        day.planned == 0 -> "Brak pytań do zaplanowania"
        day.day == today -> "${questionCount(day.planned)} · Powtórki: ${day.pendingReviews}"
        else -> "Wstępnie ${questionCount(day.planned)} · Powtórki: ${day.pendingReviews}"
    }
    val shape = MaterialTheme.shapes.large
    val color = if (day.day == today) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
    val row: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconTile(
                if (session?.completed == true) PrawkoSymbol.CHECK else PrawkoSymbol.LIST,
                accent = day.day == today || session?.completed == true,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val date = remember(day.day) { formatStudyDay(day.day) }
                Text(if (day.day == today) "Dzisiaj · $date" else date, style = MaterialTheme.typography.titleSmall)
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (session != null) PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, Modifier.size(18.dp))
        }
    }
    if (session == null) Surface(shape = shape, color = color, content = row)
    else Surface(onClick = { onSession(session.id) }, shape = shape, color = color, content = row)
}

internal fun formatStudyDay(day: Long): String =
    SimpleDateFormat("EEEE, d MMMM", Locale.forLanguageTag("pl-PL"))
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(day * DayMillis))

@Composable
internal fun ReviewStatusCounts(insights: ReviewInsights) {
    ContentCard {
        PrawkoSectionLabel("Opanowanie katalogu")
        ReviewStatus.entries.forEach { status ->
            val count = insights.count(status)
            val label = when (status) {
                ReviewStatus.NEW -> "Nowe"
                ReviewStatus.LEARNING -> "W trakcie nauki"
                ReviewStatus.DUE -> "Do powtórki"
                ReviewStatus.MASTERED -> "Opanowane"
            }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(count.toString(), style = MaterialTheme.typography.titleSmall)
                }
                ProgressTrack(count.toFloat() / insights.total.coerceAtLeast(1), "$label · $count z ${insights.total}")
            }
        }
    }
}

@Composable
internal fun LearningLoading() {
    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
        Text("Wczytywanie…", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun LearningMessage(message: String, onRetry: (() -> Unit)? = null) {
    ContentCard {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        if (onRetry != null) TextButton(onClick = onRetry) { Text("Spróbuj ponownie") }
    }
}

@Preview(name = "Mój plan nauki — DEMO", showBackground = true, widthDp = 393, heightDp = 850)
@Preview(name = "Mój plan nauki — tablet DEMO", showBackground = true, widthDp = 900, heightDp = 840, uiMode = 0x20)
@Composable
private fun StudyPlanPreview() {
    val insights = ReviewInsights(listOf(ReviewTypeTotals(QuestionType.BASIC, mapOf(ReviewStatus.NEW to 100))), 0, 0)
    val today = 20_000L
    PrawkoTheme {
        val plan = StudyPlan(today, (today..today + 6).map { PlannedDay(it, 40, 0) }, insights, null)
        Surface { StudyPlanScreen(ProgressLoad.Ready(plan), StudyGoal.STANDARD, {}, {}, {}, {}, {}, false) }
    }
}
