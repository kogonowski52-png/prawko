package pl.prawko.app.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import pl.prawko.app.domain.QuestionType
import pl.prawko.app.domain.exam.ExamCompletion
import pl.prawko.app.domain.exam.ExamSession
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.ScreenTitle
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSymbol
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun ProgressHeader(title: String, isDemo: Boolean, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.background(MaterialTheme.colorScheme.surface, CircleShape)) {
            PrawkoIcon(PrawkoSymbol.ARROW_LEFT, contentDescription = "Wróć")
        }
        ScreenTitle(title, modifier = Modifier.weight(1f))
        if (isDemo) LabelPill("DEMO")
    }
}

@Composable
internal fun ProgressLoading() {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 108.dp),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.semantics { stateDescription = "Wczytywanie danych" },
        )
    }
}

@Composable
internal fun ProgressMessage(
    title: String,
    details: String,
    icon: PrawkoSymbol,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    ContentCard {
        IconTile(icon, accent = true)
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(details, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        if (action != null && onAction != null) PrawkoPrimaryButton(action, onAction)
    }
}

internal val QuestionType.progressLabel: String
    get() = when (this) {
        QuestionType.BASIC -> "Podstawowe"
        QuestionType.SPECIALIST -> "Specjalistyczne"
    }

internal fun ExamSession.outcomeLabel(): String = when (completion) {
    ExamCompletion.COMPLETED, ExamCompletion.TIME_EXPIRED -> if (passed) "Zdany" else "Niezdany"
    ExamCompletion.ABANDONED, ExamCompletion.DEVICE_RESTARTED, ExamCompletion.MEDIA_UNAVAILABLE -> "Przerwany"
    null -> "W toku"
}

internal fun formatAttemptDate(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.forLanguageTag("pl-PL"))
        .format(Date(epochMillis))
