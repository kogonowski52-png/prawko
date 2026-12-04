package pl.prawko.app.ui.drivercenter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import pl.prawko.app.data.drivercenter.DriverCenterService
import pl.prawko.app.domain.drivercenter.DriverCenterState

internal class DriverCenterViewModel(val service: DriverCenterService) : ViewModel() {
    private val current = MutableStateFlow<DriverCenterState?>(null)
    val state = current.asStateFlow()
    private val errors = MutableStateFlow<String?>(null)
    val error = errors.asStateFlow()
    private val failed = MutableStateFlow(false)
    val readFailed = failed.asStateFlow()
    private val pending = MutableStateFlow(false)
    val saving = pending.asStateFlow()
    private val time = MutableStateFlow(service.clock.instant())
    val now = time.asStateFlow()
    private var reading: Job? = null

    init {
        read()
        viewModelScope.launch {
            while (isActive) {
                delay(30_000)
                updateTime()
            }
        }
    }

    fun read() {
        reading?.cancel()
        failed.value = false
        reading = viewModelScope.launch {
            try {
                service.state.collect { current.value = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed.value = true
            }
        }
    }

    fun updateTime() { time.value = service.clock.instant() }
    fun dismissError() { errors.value = null }
    fun showError(message: String) { errors.value = message }

    fun write(operation: suspend () -> Unit) {
        if (pending.value) return
        pending.value = true
        viewModelScope.launch {
            try {
                operation()
                updateTime()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showError("Zmiana nie została zapisana. Spróbuj ponownie.")
            } finally {
                pending.value = false
            }
        }
    }
}
