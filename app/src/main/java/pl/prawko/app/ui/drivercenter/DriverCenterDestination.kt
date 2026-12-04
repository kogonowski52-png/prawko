package pl.prawko.app.ui.drivercenter

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import pl.prawko.app.data.drivercenter.DriverCenterService
import pl.prawko.app.domain.LicenseCategory
import pl.prawko.app.domain.drivercenter.DriverCenterState
import pl.prawko.app.domain.drivercenter.DriverPortalAction
import pl.prawko.app.domain.drivercenter.DriverSection
import pl.prawko.app.domain.drivercenter.OfficialDriverSource

internal class DriverCenterFeature(val service: DriverCenterService, val portal: OfficialDriverPortal? = null)

private const val HomeRoute = "center-home"
private const val EditRoute = "center-edit"

@Composable
internal fun DriverCenterDestination(
    feature: DriverCenterFeature, activeCategory: LicenseCategory, openExam: Boolean = false,
    examOpened: () -> Unit = {}, onStudy: ((LicenseCategory) -> Unit)? = null,
) {
    val model: DriverCenterViewModel = viewModel(factory = remember(feature) { viewModelFactory { initializer { DriverCenterViewModel(feature.service) } } })
    val state by model.state.collectAsStateWithLifecycle()
    val now by model.now.collectAsStateWithLifecycle()
    val readFailed by model.readFailed.collectAsStateWithLifecycle()
    val saving by model.saving.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val category by rememberUpdatedState(activeCategory)
    val study by rememberUpdatedState(onStudy)
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val portal = feature.portal ?: remember(context) { OfficialDriverPortal.forContext(context) }
    var externalSource by rememberSaveable { mutableStateOf<OfficialDriverSource?>(null) }
    val showPortal: (DriverPortalAction) -> Unit = { externalSource = it.source }
    val back: () -> Unit = { nav.popBackStack() }

    LaunchedEffect(error) {
        error?.let {
            snackbar.showSnackbar(it)
            model.dismissError()
        }
    }
    LifecycleResumeEffect(model) {
        model.updateTime()
        onPauseOrDispose {}
    }
    LaunchedEffect(openExam) {
        if (openExam) {
            nav.navigate(DriverSection.EXAM.name) { launchSingleTop = true }
            examOpened()
        }
    }
    externalSource?.let { source ->
        DriverPortalConfirmation(DriverPortalAction(source.label, source), { externalSource = null }) {
            externalSource = null
            when (portal.open(source)) {
                DriverPortalResult.OPENED -> Unit
                DriverPortalResult.OFFLINE -> model.showError("Brak połączenia z internetem. Połącz się i spróbuj ponownie.")
                DriverPortalResult.NO_BROWSER -> model.showError("Telefon nie ma aplikacji do otwierania stron HTTPS.")
            }
        }
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets(0, 0, 0, 0), snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        NavHost(
            nav, startDestination = HomeRoute, modifier = Modifier.fillMaxSize().padding(padding),
            enterTransition = { fadeIn(tween(160)) }, exitTransition = { fadeOut(tween(160)) },
        ) {
            composable(HomeRoute) { DriverCenterHome(state, now, { nav.navigate(it.name) { launchSingleTop = true } }, study) }
            DriverSection.entries.forEach { section ->
                composable(section.name) {
                    when (section) {
                        DriverSection.EXAM -> WithDriverData(state, readFailed, section.title, back, model::read) { ready ->
                            DriverExamScreen(ready, now, model, saving, back, { nav.navigate(EditRoute) }, study)
                        }
                        DriverSection.GUIDE -> WithDriverData(state, readFailed, section.title, back, model::read) { ready ->
                            DriverGuideScreen(ready, category, model, saving, back, showPortal)
                        }
                        else -> DriverArticleScreen(section, back, showPortal)
                    }
                }
            }
            composable(EditRoute) {
                WithDriverData(state, readFailed, "Termin egzaminu", back, model::read) { ready ->
                    DriverExamEditor(ready.exam, category, saving, model, back)
                }
            }
        }
    }
}

@Composable
private fun WithDriverData(
    state: DriverCenterState?, failed: Boolean, title: String, onBack: () -> Unit, retry: () -> Unit,
    content: @Composable (DriverCenterState) -> Unit,
) {
    if (state == null || failed) DriverUnavailableScreen(title, failed, onBack, retry)
    else content(state)
}
