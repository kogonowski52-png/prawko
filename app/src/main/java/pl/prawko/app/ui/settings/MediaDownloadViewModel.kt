package pl.prawko.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.prawko.app.data.media.MediaDownloadPlan
import pl.prawko.app.data.media.MediaDownloader
import pl.prawko.app.data.media.MediaNetwork
import pl.prawko.app.data.media.MediaPackDownloadProgress
import pl.prawko.app.data.media.MediaSpaceException
import pl.prawko.app.data.media.mediaDownloadMessage

internal enum class MediaDownloadWork(val usesNetwork: Boolean = false) {
    RESTORING, TRUSTING, CHECKING(true), DOWNLOADING(true),
}

internal data class MediaDownloadState(
    val wifiOnly: Boolean = true,
    val trusted: Boolean = false,
    val network: MediaNetwork? = null,
    val work: MediaDownloadWork? = null,
    val plan: MediaDownloadPlan? = null,
    val active: MediaPackDownloadProgress? = null,
    val paused: Boolean = false,
    val error: String? = null,
) {
    val canConnect: Boolean get() = network?.allows(wifiOnly) == true
    val busy: Boolean get() = work != null
}

internal class MediaDownloadViewModel(private val downloader: MediaDownloader) : ViewModel() {
    private val current = MutableStateFlow(MediaDownloadState(trusted = downloader.pinnedIndexSha != null))
    val state = current.asStateFlow()
    private var operation: Job? = null
    private var visible = false
    private var restored = false
    private var checkOnEntry = true

    init {
        viewModelScope.launch {
            downloader.network.collect { network ->
                current.update { it.copy(network = network) }
                if (!current.value.canConnect) pause()
                checkIfReady()
            }
        }
    }

    fun enter() {
        visible = true
        if (restored) checkIfReady() else runWork(MediaDownloadWork.RESTORING) { restore() }
    }

    fun leave() {
        visible = false
        pause()
    }

    fun selectIndex(uri: Uri) = runWork(MediaDownloadWork.TRUSTING) {
        downloader.trustLocalIndex(uri)
        checkOnEntry = true
        restore()
    }

    fun setWifiOnly(enabled: Boolean) {
        if (current.value.busy) return
        current.update { it.copy(wifiOnly = enabled) }
        viewModelScope.launch {
            try {
                downloader.setWifiOnly(enabled)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                current.update { it.copy(error = "Nie udało się zapisać ustawienia Wi-Fi.") }
            }
        }
        checkIfReady()
    }

    fun checkPacks() {
        val snapshot = current.value
        if (snapshot.busy || !snapshot.trusted || !snapshot.canConnect) return
        checkOnEntry = false
        runWork(MediaDownloadWork.CHECKING) {
            downloader.prepare(snapshot.wifiOnly) { plan -> current.update { it.copy(plan = plan) } }
        }
    }

    fun download() {
        val snapshot = current.value
        val plan = snapshot.plan ?: return
        if (snapshot.busy || !snapshot.trusted || !snapshot.canConnect || plan.nextPackBytes == null) return
        val retry = plan.packs.any { it.problem != null }
        checkOnEntry = false
        runWork(MediaDownloadWork.DOWNLOADING) {
            downloader.downloadAll(snapshot.wifiOnly, recheckSizes = retry) { update, progress ->
                current.update { it.copy(plan = update, active = progress) }
            }
        }
    }

    fun pause() {
        if (current.value.work?.usesNetwork == true) operation?.cancel()
    }

    private suspend fun restore() {
        val snapshot = downloader.restore { wifiOnly, trusted -> current.update { it.copy(wifiOnly = wifiOnly, trusted = trusted) } }
        current.update { it.copy(plan = snapshot.plan, wifiOnly = snapshot.wifiOnly, trusted = snapshot.trusted) }
        restored = true
    }

    private fun checkIfReady() {
        if (visible && restored && checkOnEntry && current.value.plan?.complete != true) checkPacks()
    }

    private fun runWork(work: MediaDownloadWork, action: suspend () -> Unit) {
        if (current.value.busy) return
        current.update { it.copy(work = work, paused = false, error = null) }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                action()
            } catch (cancelled: CancellationException) {
                current.update { it.copy(paused = work.usesNetwork) }
                throw cancelled
            } catch (space: MediaSpaceException) {
                current.update {
                    it.copy(
                        plan = it.plan?.copy(freeBytes = space.availableBytes),
                        error = "Na następną paczkę potrzeba ${mediaSize(space.requiredBytes)}. " +
                            "Dostępne ${mediaSize(space.availableBytes)}. Zwolnij miejsce i ponów próbę.",
                    )
                }
            } catch (error: Exception) {
                current.update { it.copy(error = mediaDownloadMessage(error)) }
            } finally {
                current.update { it.copy(work = null, active = null) }
                checkIfReady()
            }
        }
        operation = job
        job.start()
    }
}
