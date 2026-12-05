package pl.prawko.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import pl.prawko.app.R
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.PrawkoMark
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.theme.PrawkoPalette
import pl.prawko.app.ui.theme.PrawkoTheme

@Composable
fun OnboardingScreen(onComplete: () -> Unit, modifier: Modifier = Modifier, trial: Boolean = false) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 740.dp && LocalDensity.current.fontScale <= 1.3f
        Column(
            Modifier.widthIn(max = if (wide) 930.dp else 560.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                PrawkoMark(Modifier.size(42.dp))
                Text(stringResource(R.string.brand_name), style = MaterialTheme.typography.titleLarge)
            }
            if (wide) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Welcome(Modifier.weight(1.05f))
                    StartLearning(onComplete, Modifier.weight(1f), trial)
                }
            } else {
                Welcome()
                StartLearning(onComplete, trial = trial)
            }
        }
    }
}

@Composable
private fun Welcome(modifier: Modifier = Modifier) {
    Surface(
        modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        color = PrawkoPalette.Hero, contentColor = Color.White,
    ) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LabelPill("Nauka teorii", PrawkoPalette.HeroRaised, PrawkoPalette.Mint)
            Text("Przygotuj się do prawa jazdy", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
            Text(
                "Ćwicz teorię i sprawdź się na egzaminie próbnym.",
                style = MaterialTheme.typography.bodyLarge, color = PrawkoPalette.HeroMuted,
            )
        }
    }
}

@Composable
private fun StartLearning(onComplete: () -> Unit, modifier: Modifier = Modifier, trial: Boolean) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ContentCard {
            if (trial) {
                Feature(PrawkoSymbol.EXAM, "Dwa darmowe egzaminy WORD", "Sprawdź się w pełnym egzaminie i przejrzyj swoje odpowiedzi.")
                Feature(PrawkoSymbol.BOOK, "Nauka z Zdajko Premium", "Odblokuj wszystkie moduły na wybrany okres.")
            } else {
                Feature(PrawkoSymbol.BOOK, "Nauka pytań", "Odpowiadaj we własnym tempie i wracaj do błędów.")
                Feature(PrawkoSymbol.EXAM, "Egzaminy próbne", "Wybierz symulację WORD lub szybki egzamin.")
            }
            Feature(PrawkoSymbol.SHIELD, "Postęp na urządzeniu", "Wyniki i ulubione zapisują się bez zakładania konta.")
        }
        PrawkoPrimaryButton("Przejdź do pulpitu", onComplete, Modifier.fillMaxWidth())
        Text(
            "Niezależna aplikacja edukacyjna",
            Modifier.align(Alignment.CenterHorizontally), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Feature(icon: PrawkoSymbol, title: String, description: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        IconTile(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Preview(name = "Pierwsze uruchomienie", widthDp = 360, heightDp = 790, showBackground = true)
@Composable
private fun OnboardingPreview() {
    PrawkoTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background) { OnboardingScreen({}) }
    }
}
