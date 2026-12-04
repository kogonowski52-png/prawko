package pl.prawko.app.ui.signs

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import pl.prawko.app.domain.signs.RoadSign
import pl.prawko.app.domain.signs.RoadSignsCatalog
import pl.prawko.app.domain.signs.SignGraphic
import pl.prawko.app.domain.signs.SignGroup
import pl.prawko.app.domain.signs.SignProgress
import pl.prawko.app.domain.signs.SignQuiz
import pl.prawko.app.domain.signs.normalizedSignText
import pl.prawko.app.domain.study.ReviewStatus
import pl.prawko.app.ui.components.ActionTile
import pl.prawko.app.ui.components.ContentCard
import pl.prawko.app.ui.components.IconTile
import pl.prawko.app.ui.components.LabelPill
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoPrimaryButton
import pl.prawko.app.ui.components.PrawkoSectionLabel
import pl.prawko.app.ui.components.PrawkoSymbol
import pl.prawko.app.ui.components.ProgressTrack
import pl.prawko.app.ui.study.StudyHeader

internal typealias LoadSignGraphic = suspend (SignGraphic) -> Bitmap

@Composable
internal fun RoadSignsShortcut(onClick: () -> Unit) {
    ActionTile("Znaki drogowe", PrawkoSymbol.LAYERS, onClick, Modifier.fillMaxWidth(), "Katalog, quizy i powtórki")
}

@Composable
internal fun SignsLayout(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 780.dp).fillMaxWidth().testTag("signs-list"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("title") { StudyHeader(title, onBack) }
            content()
        }
    }
}

@Composable
internal fun SignsMessage(title: String, message: String, retry: (() -> Unit)? = null) {
    ContentCard {
        PrawkoSectionLabel(title)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (retry != null) OutlinedButton(onClick = retry) { Text("Spróbuj ponownie") }
    }
}

@Composable
internal fun SignsHome(
    catalog: SignCatalogState,
    progress: Map<String, SignProgress>,
    active: ActiveSignQuiz?,
    mistakes: Int,
    due: Int,
    loadGraphic: LoadSignGraphic,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenList: (String) -> Unit,
    onSign: (RoadSign) -> Unit,
    onQuiz: () -> Unit,
    onOpenQuiz: () -> Unit,
    onReview: (Boolean) -> Unit,
    onHistory: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    SignsLayout("Znaki drogowe", onBack) {
        when (catalog) {
            SignCatalogState.Loading -> item("loading") { SignsLoading("Wczytywanie katalogu znaków") }
            SignCatalogState.Invalid -> item("invalid") {
                SignsMessage("Błąd odczytu katalogu", "Nie udało się sprawdzić plików znaków.", onRetry)
            }
            SignCatalogState.Missing -> item("missing") {
                SignsMessage("Katalog znaków w przygotowaniu", "Przeglądanie i quizy będą dostępne po udostępnieniu zweryfikowanego katalogu.")
            }
            is SignCatalogState.Ready -> {
                val data = catalog.catalog
                item("search") { SignsSearch(query) { query = it } }
                if (query.isNotBlank()) {
                    signList(data.search(query), progress, loadGraphic, onSign, "Nie znaleziono znaków. Wpisz inny kod lub fragment nazwy.")
                } else {
                    item("study-progress") { SignsProgressCard(data, progress, active, onQuiz, onOpenQuiz) }
                    item("reviews") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SignShortcut("Powtórz błędy", if (mistakes == 0) "Brak błędów" else "$mistakes do ćwiczenia", PrawkoSymbol.REPLAY, Modifier.weight(1f), mistakes > 0 && active != null && active.quiz == null) { onReview(true) }
                            SignShortcut("Powtórki na dziś", if (due == 0) "Brak zadań na dziś" else "$due do ćwiczenia", PrawkoSymbol.CLOCK, Modifier.weight(1f), due > 0 && active != null && active.quiz == null) { onReview(false) }
                        }
                    }
                    item("collections") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SignDirectoryRow("Ulubione znaki", progress.count { (id, value) -> id in data.byId && value.favorite }.toString(), PrawkoSymbol.STAR) { onOpenList("favorites") }
                            SignDirectoryRow("Historia quizów", null, PrawkoSymbol.LIST, onHistory)
                        }
                    }
                    val recent = progress.values.filter { it.lastSeenAt != null && it.signId in data.byId }
                        .sortedByDescending(SignProgress::lastSeenAt).take(4)
                    if (recent.isNotEmpty()) {
                        item("recent") { PrawkoSectionLabel("Ostatnio przeglądane") }
                        items(recent, key = { "recent:${it.signId}" }) { entry ->
                            val sign = data.byId.getValue(entry.signId)
                            SignRow(sign, entry.favorite, loadGraphic) { onSign(sign) }
                        }
                    }
                    item("groups") { PrawkoSectionLabel("Grupy znaków") }
                    items(SignGroup.entries.filter { group -> data.signs.any { it.group == group } }, key = { it.name }) { group ->
                        SignDirectoryRow(group.title, data.signs.count { it.group == group }.toString(), PrawkoSymbol.LAYERS) { onOpenList(group.name) }
                    }
                    val cycling = data.signs.count { it.relatedToCycling }
                    if (cycling > 0) item("cycling") {
                        SignDirectoryRow("Znaki i sygnały dla rowerzystów", cycling.toString(), PrawkoSymbol.LAYERS) { onOpenList("cycling") }
                    }
                }
            }
        }
        if (catalog == SignCatalogState.Missing || catalog == SignCatalogState.Invalid) {
            if (active?.quiz != null) item("resume") { SignDirectoryRow("Wznów quiz", null, PrawkoSymbol.REPLAY, onOpenQuiz) }
            item("history") { SignDirectoryRow("Historia quizów", null, PrawkoSymbol.LIST, onHistory) }
        }
    }
}

@Composable
private fun SignsProgressCard(
    catalog: RoadSignsCatalog, progress: Map<String, SignProgress>, active: ActiveSignQuiz?, onQuiz: () -> Unit, onOpenQuiz: () -> Unit,
) {
    val seen = catalog.signs.count { progress[it.id]?.lastSeenAt != null }
    val current = active?.quiz
    ContentCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(PrawkoSymbol.BOOK, accent = true)
            Column(Modifier.weight(1f)) {
                Text("Poznane znaki", style = MaterialTheme.typography.titleMedium)
                Text("$seen z ${catalog.signs.size}", style = MaterialTheme.typography.titleLarge)
            }
        }
        ProgressTrack(seen.toFloat() / catalog.signs.size, "Poznane znaki: $seen z ${catalog.signs.size}")
        if (!catalog.isComplete) Text("Katalog częściowy", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Aktualność przepisów wymaga potwierdzenia przed wydaniem.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (current != null) Text("Rozpoczęty quiz · pytanie ${current.position + 1} z ${current.questions.size}", style = MaterialTheme.typography.bodyMedium)
        PrawkoPrimaryButton(
            if (current == null) "Rozpocznij quiz" else "Wznów quiz",
            if (current == null) onQuiz else onOpenQuiz, Modifier.fillMaxWidth(),
            enabled = active != null,
        )
    }
}

@Composable
private fun SignShortcut(title: String, detail: String, icon: PrawkoSymbol, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    if (enabled) ActionTile(title, icon, onClick, modifier, detail)
    else ContentCard(modifier) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SignDirectoryRow(title: String, count: String?, icon: PrawkoSymbol, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            count?.let { LabelPill(it) }
            PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun SignsBrowse(
    catalog: RoadSignsCatalog, collection: String, progress: Map<String, SignProgress>, loadGraphic: LoadSignGraphic,
    onBack: () -> Unit, onSign: (RoadSign) -> Unit,
) {
    val group = SignGroup.entries.firstOrNull { it.name == collection }
    val title = when (collection) {
        "favorites" -> "Ulubione znaki"
        "cycling" -> "Znaki dla rowerzystów"
        else -> group?.title ?: "Katalog znaków"
    }
    var query by rememberSaveable(collection) { mutableStateOf("") }
    val signs = catalog.search(query, group, cyclingOnly = collection == "cycling").filter {
        collection != "favorites" || progress[it.id]?.favorite == true
    }
    SignsLayout(title, onBack) {
        item("browseSearch") { SignsSearch(query) { query = it } }
        signList(signs, progress, loadGraphic, onSign, if (collection == "favorites" && query.isBlank()) {
            "Dodaj znak do ulubionych z jego ekranu szczegółów."
        } else "Brak znaków pasujących do wyszukiwania.")
    }
}

private fun LazyListScope.signList(
    signs: List<RoadSign>, progress: Map<String, SignProgress>, loadGraphic: LoadSignGraphic,
    onSign: (RoadSign) -> Unit, emptyHint: String,
) {
    if (signs.isEmpty()) item("empty") { SignsMessage("Brak wyników", emptyHint) }
    items(signs, key = { it.id }) { sign -> SignRow(sign, progress[sign.id]?.favorite == true, loadGraphic) { onSign(sign) } }
}

@Composable
internal fun SignRow(sign: RoadSign, favorite: Boolean, loadGraphic: LoadSignGraphic, onOpen: () -> Unit) {
    Surface(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SignArtwork(sign.graphic, loadGraphic, null, Modifier.size(64.dp), 7)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(sign.code, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(sign.name, style = MaterialTheme.typography.titleMedium)
            }
            if (favorite) PrawkoIcon(PrawkoSymbol.STAR, Modifier.size(17.dp), contentDescription = "Ulubiony")
            PrawkoIcon(PrawkoSymbol.CHEVRON_RIGHT, Modifier.size(17.dp))
        }
    }
}

@Composable
internal fun SignDetail(
    sign: RoadSign, progress: SignProgress?, day: Long, canPractice: Boolean, active: SignQuiz?, loadGraphic: LoadSignGraphic,
    onBack: () -> Unit, onViewed: () -> Unit, onFavorite: () -> Unit, onPractice: () -> Unit, onResume: () -> Unit,
) {
    LaunchedEffect(sign.id) { onViewed() }
    val uriHandler = LocalUriHandler.current
    SignsLayout(sign.code, onBack) {
        item("image") { SignArtwork(sign.graphic, loadGraphic, "Znak ${sign.code}: ${sign.name}", Modifier.fillMaxWidth().heightIn(min = 176.dp, max = 250.dp), 22) }
        item("name") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(sign.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    IconButton(onClick = onFavorite, modifier = Modifier.semantics { stateDescription = if (progress?.favorite == true) "Zapisany w ulubionych" else "Poza ulubionymi" }) {
                        PrawkoIcon(
                            PrawkoSymbol.STAR, Modifier.size(23.dp),
                            tint = if (progress?.favorite == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            contentDescription = if (progress?.favorite == true) "Usuń z ulubionych" else "Dodaj do ulubionych",
                        )
                    }
                }
                LabelPill((progress?.status(day) ?: ReviewStatus.NEW).label())
            }
        }
        item("meaning") {
            ContentCard {
                PrawkoSectionLabel("Znaczenie")
                Text(sign.meaning, style = MaterialTheme.typography.bodyLarge)
                val summary = normalizedSignText(sign.summary)
                if (summary != normalizedSignText(sign.name) && summary != normalizedSignText(sign.meaning)) {
                    PrawkoSectionLabel("W skrócie")
                    Text(sign.summary, style = MaterialTheme.typography.bodyMedium)
                }
                sign.conditions?.let {
                    PrawkoSectionLabel("Warunki i wyjątki")
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (active != null || canPractice) item("practice") {
            PrawkoPrimaryButton(if (active != null) "Wznów quiz" else "Ćwicz ten znak", if (active != null) onResume else onPractice, Modifier.fillMaxWidth())
        }
        item("source") {
            ContentCard {
                PrawkoSectionLabel("Podstawa prawna")
                SelectionContainer { Text("${sign.citation.publication} · ${sign.citation.reference}", style = MaterialTheme.typography.bodyMedium) }
                TextButton(onClick = { runCatching { uriHandler.openUri(sign.citation.url) } }) { Text("Otwórz akt prawny") }
                Text("Grafika · ${sign.graphic.rights}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { runCatching { uriHandler.openUri(sign.graphic.source) } }) { Text("Źródło grafiki") }
            }
        }
    }
}

@Composable
internal fun SignsLoading(label: String) {
    Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(28.dp).semantics { stateDescription = label })
    }
}

@Composable
private fun SignsSearch(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query, onValueChange = { onChange(it.take(160)) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Szukaj po kodzie, nazwie lub znaczeniu") },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton(onClick = { onChange("") }) { PrawkoIcon(PrawkoSymbol.CLOSE, contentDescription = "Wyczyść wyszukiwanie") } }
        } else null,
        shape = MaterialTheme.shapes.large,
    )
}

@Composable
internal fun SignArtwork(graphic: SignGraphic, loadGraphic: LoadSignGraphic, label: String?, modifier: Modifier, inset: Int) {
    key(graphic.sha256) {
        val result by produceState<Result<Bitmap>?>(null, graphic, loadGraphic) {
            value = try {
                Result.success(loadGraphic(graphic))
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                Result.failure(failure)
            }
        }
        Surface(modifier, shape = MaterialTheme.shapes.medium, color = Color(0xFFF9FAF8), contentColor = Color(0xFF172321)) {
            Box(Modifier.padding(inset.dp), contentAlignment = Alignment.Center) {
                val bitmap = result?.getOrNull()
                when {
                    bitmap != null -> Image(bitmap.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    result == null -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF23654E))
                    else -> Text("Brak grafiki", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun ReviewStatus.label(): String = when (this) {
    ReviewStatus.NEW -> "Nowy"
    ReviewStatus.LEARNING -> "W trakcie nauki"
    ReviewStatus.DUE -> "Do powtórki"
    ReviewStatus.MASTERED -> "Opanowany"
}
