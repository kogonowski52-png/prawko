package pl.prawko.app.ui.signs

import android.net.Uri
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import pl.prawko.app.domain.signs.RoadSign
import pl.prawko.app.domain.signs.RoadSignsCatalog
import pl.prawko.app.domain.signs.SignGroup
import pl.prawko.app.domain.signs.SignQuizGenerator
import pl.prawko.app.domain.signs.SignQuizMode
import pl.prawko.app.domain.signs.signsToReview

private const val Home = "home"
private const val Browse = "browse"
private const val Detail = "detail"
private const val Setup = "setup"
private const val Quiz = "quiz"
private const val History = "history"
private const val Result = "result"

@Composable
internal fun RoadSignsDestination(feature: RoadSignsFeature, backToApp: () -> Unit) {
    val model: RoadSignsViewModel = viewModel(factory = remember(feature) { viewModelFactory { initializer { RoadSignsViewModel(feature) } } })
    val status by model.catalog.collectAsStateWithLifecycle()
    val progress by model.progress.collectAsStateWithLifecycle()
    val active by model.active.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val day by model.today.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val catalog by rememberUpdatedState((status as? SignCatalogState.Ready)?.catalog)
    val currentQuiz by rememberUpdatedState(active?.quiz)
    val generator by rememberUpdatedState(remember(catalog) { catalog?.let(::SignQuizGenerator) })
    val mistakes = remember(catalog, progress, day) { catalog?.signsToReview(progress, day, mistakesOnly = true).orEmpty() }
    val due = remember(catalog, progress, day) { catalog?.signsToReview(progress, day, mistakesOnly = false).orEmpty() }
    val canReview by rememberUpdatedState(remember(generator, mistakes) { generator?.eligible(SignQuizMode.REVIEW, mistakes).orEmpty() })
    val canReviewToday by rememberUpdatedState(remember(generator, due) { generator?.eligible(SignQuizMode.REVIEW, due).orEmpty() })
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }

    val openSign: (RoadSign) -> Unit = { nav.go("$Detail/${Uri.encode(it.id)}") }
    val openQuiz: () -> Unit = { nav.go(Quiz) }
    val back: () -> Unit = { if (!nav.popBackStack()) backToApp() }
    val openSetup: () -> Unit = { if (currentQuiz != null) openQuiz() else nav.go(Setup) }
    val openResult: (String) -> Unit = { nav.go("$Result/${Uri.encode(it)}") }

    LifecycleResumeEffect(model) {
        model.refreshDay()
        onPauseOrDispose {}
    }
    LaunchedEffect(error) {
        error?.let { snackbar.showSnackbar(it); model.acknowledgeError() }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets(0, 0, 0, 0), snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        NavHost(
            nav, startDestination = Home, modifier = Modifier.fillMaxSize().padding(padding),
            enterTransition = { fadeIn(tween(160)) }, exitTransition = { fadeOut(tween(160)) },
        ) {
            composable(Home) {
                SignsHome(
                    status, progress, active, canReview.size, canReviewToday.size, model.loadGraphic, backToApp,
                    onRetry = { model.load() }, onOpenList = { nav.go("$Browse/$it") }, onSign = openSign,
                    onQuiz = openSetup, onOpenQuiz = openQuiz,
                    onReview = { byMistakes ->
                        val count = if (byMistakes) canReview.size else canReviewToday.size
                        model.start(SignQuizMode.REVIEW, null, minOf(count, 20), openQuiz, mistakesOnly = byMistakes)
                    },
                    onHistory = { nav.go(History) },
                )
            }
            composable("$Browse/{collection}") { entry ->
                WithCatalog(catalog, status, back) {
                    SignsBrowse(it, entry.arguments?.getString("collection").orEmpty(), progress, model.loadGraphic, back, openSign)
                }
            }
            composable("$Detail/{id}") { entry ->
                WithCatalog(catalog, status, back) { source ->
                    val sign = source.byId[entry.arguments?.getString("id")]
                    if (sign == null) {
                        SignsLayout("Szczegóły znaku", back) { item { SignsMessage("Znak niedostępny", "Sprawdź aktualny katalog znaków.") } }
                    } else {
                        val practiceMode = listOf(SignQuizMode.MEANING, SignQuizMode.CLAIM).firstOrNull { mode ->
                            generator?.eligible(mode, listOf(sign)).orEmpty().isNotEmpty()
                        }
                        SignDetail(
                            sign, progress[sign.id], day, practiceMode != null,
                            currentQuiz, model.loadGraphic, back, { model.viewed(sign.id) }, { model.favorite(sign.id) },
                            { if (practiceMode != null) model.start(practiceMode, null, 1, openQuiz, setOf(sign.id)) }, openQuiz,
                        )
                    }
                }
            }
            composable(Setup) {
                WithCatalog(catalog, status, back) { source ->
                    val groups = remember(source) { SignGroup.entries.filter { group -> source.signs.any { it.group == group } } }
                    SignQuizSetup(groups, { mode, group ->
                        val candidates = (if (mode == SignQuizMode.REVIEW) canReview else source.signs)
                            .filter { group == null || it.group == group }
                        generator?.eligible(mode, candidates).orEmpty().size
                    }, busy || active == null || currentQuiz != null, back) { mode, group, length -> model.start(mode, group, length, openQuiz) }
                }
            }
            composable(Quiz) {
                val quiz = currentQuiz
                val source = catalog
                when {
                    quiz != null && source != null -> SignQuizRun(
                        source, quiz, model.loadGraphic, busy, back,
                        onSelect = { model.select(quiz, it) }, onCheck = { model.check(quiz) },
                        onAdvance = { model.advance(quiz) { id ->
                            nav.navigate("$Result/${Uri.encode(id)}") { popUpTo(Home) }
                        } },
                        onDiscard = { model.discard(quiz) { nav.popBackStack(Home, false) } },
                    )
                    active == null || status == SignCatalogState.Loading || busy -> SignsLayout("Quiz o znakach", back) { item { SignsLoading("Wczytywanie quizu") } }
                    quiz != null -> SignsLayout("Quiz o znakach", back) {
                        item { SignsMessage("Brak plików do wznowienia", "Załaduj zweryfikowany katalog, aby wrócić do quizu.") }
                        item { TextButton(onClick = { model.discard(quiz) { nav.popBackStack(Home, false) } }) { Text("Zakończ quiz") } }
                    }
                    else -> SignsLayout("Quiz o znakach", back) { item { SignsMessage("Brak aktywnego quizu", "Rozpocznij quiz z ekranu znaków drogowych.") } }
                }
            }
            composable(History) {
                val history by model.history.collectAsStateWithLifecycle()
                SignQuizHistory(history, back, openResult)
            }
            composable("$Result/{id}") { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                val result by remember(id, model) { model.quiz(id) }.collectAsStateWithLifecycle(initialValue = null)
                val completed = result?.takeIf { it.completedAt != null }
                if (completed != null) {
                    val mistakeIds = remember(completed) { completed.mistakes.toSet() }
                    val toRepeat = remember(catalog, generator, mistakeIds) {
                        generator?.eligible(SignQuizMode.REVIEW, catalog?.signs.orEmpty().filter { it.id in mistakeIds }).orEmpty().mapTo(hashSetOf()) { it.id }
                    }
                    SignQuizResult(completed, catalog, model.loadGraphic, active != null && currentQuiz == null && toRepeat.isNotEmpty(), currentQuiz != null,
                        back, openSetup, { model.start(SignQuizMode.REVIEW, null, toRepeat.size, openQuiz, toRepeat) }, openSign,
                    )
                } else SignsLayout("Wynik quizu", back) { item { SignsLoading("Wczytywanie wyniku") } }
            }
        }
    }
}

private fun NavHostController.go(route: String) = navigate(route) { launchSingleTop = true }

@Composable
private fun WithCatalog(source: RoadSignsCatalog?, status: SignCatalogState, back: () -> Unit, content: @Composable (RoadSignsCatalog) -> Unit) {
    if (source != null) content(source)
    else SignsLayout("Znaki drogowe", back) {
        item {
            if (status == SignCatalogState.Loading) SignsLoading("Wczytywanie katalogu znaków")
            else SignsMessage("Katalog znaków niedostępny", "Wróć do ekranu znaków drogowych, aby sprawdzić dostępność katalogu.")
        }
    }
}
