package pl.prawko.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.prawko.app.data.media.MediaFolderImport
import pl.prawko.app.data.media.MediaImportPlan
import pl.prawko.app.data.media.MediaSpaceException
import pl.prawko.app.data.media.mediaImportMessage

internal enum class MediaFolderWork { IDLE, INSPECTING, INSTALLING }

internal data class MediaFolderState(
    val plan: MediaImportPlan? = null,
    val work: MediaFolderWork = MediaFolderWork.IDLE,
    val selected: Boolean = false,
    val sessionOnly: Boolean = false,
    val paused: Boolean = false,
    val currentPack: String? = null,
    val error: String? = null,
) {
    val busy: Boolean get() = work != MediaFolderWork.IDLE
}

internal class MediaFolderViewModel(
    private val version: String,
    private val importer: MediaFolderImport,
) : ViewModel() {
    private val mutableState = MutableStateFlow(MediaFolderState())
    val state = mutableState.asStateFlow()
    private var selectedFolder: Uri? = null
    private var operation: Job? = null

    init {
        runWork(MediaFolderWork.INSPECTING) {
            importer.rememberedFolder(version)?.let { uri ->
                selectedFolder = uri
                mutableState.update { it.copy(selected = true) }
                inspect(uri)
            }
        }
    }

    fun selectFolder(uri: Uri) = runWork(MediaFolderWork.INSPECTING) {
        selectedFolder = uri
        mutableState.update { it.copy(plan = null, selected = true, paused = false, sessionOnly = false) }
        inspect(uri)
        val saved = importer.rememberSelection(version, uri)
        mutableState.update { it.copy(sessionOnly = !saved) }
    }

    fun refresh() {
        val uri = selectedFolder ?: return
        runWork(MediaFolderWork.INSPECTING) { inspect(uri) }
    }

    fun install() {
        val folder = selectedFolder ?: return
        val snapshot = mutableState.value
        val recheck = snapshot.paused || snapshot.plan?.hasInstallFailures == true
        runWork(if (recheck) MediaFolderWork.INSPECTING else MediaFolderWork.INSTALLING) {
            val plan = if (recheck) inspect(folder) else snapshot.plan ?: return@runWork
            if (!plan.readyToInstall) return@runWork
            mutableState.update { it.copy(work = MediaFolderWork.INSTALLING, paused = false) }
            importer.install(plan) { progress, currentPack ->
                mutableState.update { it.copy(plan = progress, currentPack = currentPack) }
            }
        }
    }

    fun pause() {
        operation?.cancel()
    }

    private suspend fun inspect(folder: Uri): MediaImportPlan =
        importer.inspect(version, folder).also { plan ->
            mutableState.update { it.copy(plan = plan, paused = false) }
        }

    private fun runWork(work: MediaFolderWork, block: suspend () -> Unit) {
        if (mutableState.value.busy) return
        mutableState.update { it.copy(work = work, error = null) }
        operation = viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(paused = it.selected) }
                throw cancelled
            } catch (space: MediaSpaceException) {
                mutableState.update {
                    it.copy(
                        plan = it.plan?.copy(availableBytes = space.availableBytes),
                        paused = true,
                        error = "Za mało miejsca na następną paczkę. Potrzeba ${mediaSize(space.requiredBytes)}, " +
                            "dostępne ${mediaSize(space.availableBytes)}.",
                    )
                }
            } catch (error: Exception) {
                mutableState.update { it.copy(plan = null, error = mediaImportMessage(error)) }
            } finally {
                mutableState.update { it.copy(work = MediaFolderWork.IDLE, currentPack = null) }
            }
        }
    }
}

internal fun mediaSize(bytes: Long): String {
    val mib = 1024.0 * 1024
    val locale = Locale.forLanguageTag("pl-PL")
    return if (bytes >= 1024 * mib) {
        String.format(locale, "%.2f GiB", bytes / (1024 * mib))
    } else {
        String.format(locale, "%.1f MiB", bytes / mib)
    }
}
