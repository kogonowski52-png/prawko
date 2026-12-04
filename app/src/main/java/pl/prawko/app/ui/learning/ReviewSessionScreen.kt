package pl.prawko.app.ui.learning

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.prawko.app.domain.MediaRepository
import pl.prawko.app.domain.study.ReviewKind
import pl.prawko.app.domain.study.ReviewSessionSummary
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.progress.ProgressLoad
import pl.prawko.app.ui.study.StudyHeader
import pl.prawko.app.ui.study.StudyQuestion
import pl.prawko.app.ui.study.StudyQuestionState
import pl.prawko.app.ui.study.StudySpeechControlsConfig
import pl.prawko.app.ui.study.rememberStudySpeechPlayer
import pl.prawko.app.data.theory.TheoryContent
import pl.prawko.app.ui.theme.PrawkoPalette
import pl.prawko.app.ui.theme.PrawkoTheme

@Composable
internal fun ReviewSessionScreen(
    model: ReviewSessionViewModel,
    media: MediaRepository,
    onBack: () -> Unit,
    onReloadCatalog: () -> Unit,
    onPlan: () -> Unit,
    premiumActive: Boolean = false,
    onPremium: () -> Unit = onBack,
    theory: TheoryContent? = null,
    speech: StudySpeechControlsConfig? = null,
) {
    val sessionLoad by model.session.collectAsStateWithLifecycle()
    val catalog by model.questions.collectAsStateWithLifecycle()
    val favorite by model.favorite.collectAsStateWithLifecycle()
    val writes by model.writes.collectAsStateWithLifecycle()
    BackHandler(enabled = writes.saving) {}

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val content = Modifier.widthIn(max = 1040.dp).fillMaxWidth()
        val session = (sessionLoad as? ProgressLoad.Ready)?.data
        val current = session?.current
        val question = (catalog as? ProgressLoad.Ready)?.data?.get(current?.questionId)
        val speechPlayer = if (speech != null && question != null && session != null && !session.summary.completed &&
            (!session.requiresPremium || premiumActive)
        ) rememberStudySpeechPlayer() else null

        when {
            sessionLoad == ProgressLoad.Failed || catalog == ProgressLoad.Failed -> Column(content.padding(20.dp)) {
                StudyHeader("Inteligentne powtórki", onBack)
                LearningMessage("Nie udało się odczytać sesji.", onRetry = {
                    model.reload()
                    onReloadCatalog()
                })
            }
            session?.requiresPremium == true && !premiumActive -> Column(content.padding(20.dp)) {
                StudyHeader("Trening PRO", onBack)
                LearningMessage("Ta sesja jest dostępna z aktywnym Premium.")
                PrawkoPrimaryButton("Zobacz Zdajko Premium", onPremium, Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            session?.summary?.completed == true -> ReviewSessionComplete(session.summary, onBack, onPlan, content, session.requiresPremium)
            session != null && current != null && question != null -> key(session.summary.id, current.position) {
                val checked = current.correct != null
                StudyQuestion(
                    question = question,
                    state = StudyQuestionState(
                        index = current.position,
                        total = session.summary.total,
                        selection = current.selection,
                        checked = checked,
                        selectionLocked = checked || writes.saving,
                        saving = writes.saving,
                        answerSaveFailed = writes.answerError,
                        favorite = favorite?.takeIf { it.first == question.id }?.second == true,
                        favoriteEnabled = !writes.saving && favorite?.first == question.id,
                        favoriteError = writes.favoriteError,
                    ),
                    mediaRepository = media,
                    onBack = onBack,
                    onSelect = { model.select(current, question, it) },
                    onCheck = { model.check(current, question) },
                    onNext = { model.next(current) },
                    onFavorite = { model.toggleFavorite(question) },
                    modifier = content,
                    theory = theory,
                    speech = speech,
                    speechPlayer = speechPlayer,
                    reviewLabel = when (current.kind) {
                        ReviewKind.NEW -> "Nowe pytanie"
                        ReviewKind.MISTAKE -> "Powtórka po błędzie"
                        ReviewKind.REPEATED_MISTAKES -> "Powtórka po kilku błędach"
                        ReviewKind.CONSOLIDATION -> "Powtórka utrwalająca"
                    },
                )
            }
            else -> Column(content.padding(20.dp)) {
                StudyHeader("Inteligentne powtórki", onBack)
                if (sessionLoad == ProgressLoad.Loading || catalog == ProgressLoad.Loading) LearningLoading()
                else LearningMessage("Ta sesja jest niedostępna w bieżącym katalogu.")
            }
        }
    }
}

@Composable
private fun ReviewSessionComplete(
    summary: ReviewSessionSummary,
    onBack: () -> Unit,
    onPlan: () -> Unit,
    modifier: Modifier = Modifier,
    training: Boolean = false,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        StudyHeader("Podsumowanie sesji", onBack)
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = PrawkoPalette.Hero, contentColor = Color.White) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${summary.solved} z ${summary.total}", style = MaterialTheme.typography.displaySmall, color = PrawkoPalette.Mint)
                Text("rozwiązanych pytań", style = MaterialTheme.typography.titleMedium)
                ProgressTrack(summary.solved.toFloat() / summary.total, "Sesja ukończona", color = PrawkoPalette.Mint, track = PrawkoPalette.HeroRaised)
            }
        }
        ContentCard {
            Text("Poprawne odpowiedzi · ${summary.correct}", style = MaterialTheme.typography.titleMedium)
            Text("Błędy · ${summary.solved - summary.correct}", style = MaterialTheme.typography.titleMedium)
            Text("Do ponownego utrwalenia · ${summary.repeatAgain}", style = MaterialTheme.typography.titleMedium)
            Text("Zapisane odpowiedzi pomogą dobrać pytania na kolejne dni.", style = MaterialTheme.typography.bodyMedium)
        }
        PrawkoPrimaryButton(if (training) "Zakończ" else "Wróć do planu dnia", if (training) onBack else onPlan, Modifier.fillMaxWidth())
    }
}

@Preview(name = "Podsumowanie powtórek DEMO", showBackground = true, widthDp = 393, heightDp = 850)
@Composable
private fun ReviewSessionCompletePreview() {
    PrawkoTheme {
        val demo = ReviewSessionSummary("DEMO", 20_000, 20, 20, 20, 16, 8, 0)
        Surface { ReviewSessionComplete(demo, {}, {}, Modifier.fillMaxWidth()) }
    }
}
