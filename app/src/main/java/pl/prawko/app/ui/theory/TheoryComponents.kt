package pl.prawko.app.ui.theory

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.prawko.app.data.theory.TheoryContent
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.correctChoice
import pl.prawko.app.domain.textFor
import pl.prawko.app.domain.theory.TheoryCitation
import pl.prawko.app.domain.theory.TheoryExplanation
import pl.prawko.app.domain.theory.TheoryFigure
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.study.StudyHeader

@Composable
internal fun TheoryShortcut(onClick: () -> Unit) {
    ActionTile("Kurs teorii", PrawkoSymbol.BOOK, onClick, Modifier.fillMaxWidth(),
        "Lekcje, sprawdziany i nauka działami", accent = true)
}

@Composable
internal fun TheoryLoading(title: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        StudyHeader(title, onBack)
        CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable
internal fun TheoryUnavailable(title: String, message: String, onBack: () -> Unit, retry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        StudyHeader(title, onBack)
        ContentCard {
            Text(message, style = MaterialTheme.typography.bodyLarge)
            if (retry != null) PrawkoPrimaryButton("Spróbuj ponownie", retry, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun TheorySourceLink(citation: TheoryCitation) {
    val context = LocalContext.current
    var failed by remember(citation) { mutableStateOf(false) }
    Column {
        Text(citation.provision, style = MaterialTheme.typography.labelLarge)
        Text("Sprawdzono ${citation.checkedOn}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = {
            failed = try {
                context.startActivity(Intent(Intent.ACTION_VIEW, citation.source.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
                false
            } catch (_: ActivityNotFoundException) {
                true
            } catch (_: SecurityException) {
                true
            }
        }) { Text(citation.source.title) }
        if (failed) Text("Otwórz źródło w przeglądarce. ${citation.source.url}", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun TheoryIllustration(figure: TheoryFigure, content: TheoryContent) {
    val result by produceState<Result<Bitmap>?>(null, figure, content) {
        value = theoryLoad { content.illustration(figure) }
            .onFailure { Log.w("PrawkoTheory", "Nie można wyświetlić znaku ${figure.signId}.", it) }
    }
    val bitmap = result?.getOrNull()
    if (bitmap != null) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Image(bitmap.asImageBitmap(), null, Modifier.widthIn(max = 220.dp).heightIn(max = 132.dp))
                }
            }
            Text(figure.caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else if (result?.isFailure == true) {
        Text("Ilustracja niedostępna · ${figure.caption}", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun TheoryAnswerExplanation(question: Question, content: TheoryContent?) {
    var expanded by rememberSaveable(question.id, question.datasetVersion) { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Zwiń wyjaśnienie" else "Dlaczego taka odpowiedź?")
    }
    if (expanded) {
        val result by produceState<Result<TheoryExplanation?>?>(null, question, content) {
            value = theoryLoad {
                val materials = content?.questions()
                withContext(Dispatchers.Default) { materials?.explanation(question) }
            }
        }
        val reveal = remember { BringIntoViewRequester() }
        val loaded = result
        ContentCard(Modifier.bringIntoViewRequester(reveal)) {
            Text("Wyjaśnienie odpowiedzi", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            val announcement = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            val item = loaded?.getOrNull()
            when {
                loaded == null -> Text("Wczytywanie wyjaśnienia…", announcement)
                loaded.isFailure -> Text("Nie udało się odczytać wyjaśnienia.", announcement)
                item == null -> Text("Do tego pytania nie ma jeszcze zweryfikowanego wyjaśnienia.", announcement)
                else -> {
                    val correct = question.answers.correctChoice
                    Text("Poprawna odpowiedź · ${question.answers.textFor(correct)}", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Text(item.body, style = MaterialTheme.typography.bodyLarge)
                    Text("Zasada", style = MaterialTheme.typography.titleSmall)
                    Text(item.rule, style = MaterialTheme.typography.bodyMedium)
                    if (content != null) item.figure?.let { TheoryIllustration(it, content) }
                    Text("Podstawa prawna", style = MaterialTheme.typography.titleSmall)
                    TheorySourceLink(item.citation)
                }
            }
        }
        LaunchedEffect(reveal, loaded != null) { reveal.bringIntoView() }
    }
}

internal suspend fun <T> theoryLoad(load: suspend () -> T): Result<T> = try {
    Result.success(load())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}
