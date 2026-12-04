package pl.prawko.app.ui.study

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.prawko.app.domain.study.StudySpeechRate
import pl.prawko.app.domain.study.splitStudySpeech

internal enum class StudySpeechStatus {
    IDLE, PREPARING, SPEAKING, NO_POLISH_VOICE, FAILED,
}

/** Commands and state changes run on the main thread. The engine is opened on the first request. */
internal class StudySpeechPlayer(private val context: Context) {
    var status by mutableStateOf(StudySpeechStatus.IDLE)
        private set

    private data class Request(val text: String, val rate: StudySpeechRate)

    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var ready = false
    private var closed = false
    private var request: Request? = null
    private var nextId = 0L
    private var activePrefix: String? = null
    private var lastUtterance: String? = null

    fun play(text: String, rate: StudySpeechRate) {
        if (closed) return
        stop()
        request = Request(text, rate)
        status = StudySpeechStatus.PREPARING
        try {
            if (ready) {
                enqueue()
            } else if (engine == null) {
                engine = TextToSpeech(context) { result -> main.post { configure(result) } }
            }
        } catch (_: RuntimeException) {
            unavailable(StudySpeechStatus.FAILED)
        }
    }

    fun stop() {
        request = null
        activePrefix = null
        lastUtterance = null
        if (ready) engine?.stop()
        if (status == StudySpeechStatus.PREPARING || status == StudySpeechStatus.SPEAKING) {
            status = StudySpeechStatus.IDLE
        }
    }

    fun close() {
        closed = true
        stop()
        engine?.shutdown()
        engine = null
        ready = false
    }

    private fun configure(result: Int) {
        val speaker = engine ?: return
        if (closed) return
        if (result != TextToSpeech.SUCCESS) {
            unavailable(StudySpeechStatus.FAILED)
            return
        }

        try {
            val voice = speaker.voices.orEmpty().filter { it.isPolishOffline() }
                .maxWithOrNull(compareBy<Voice>({ it.locale.country == "PL" }, { it.quality }, { -it.latency }))
            if (voice == null || speaker.setVoice(voice) != TextToSpeech.SUCCESS) {
                unavailable(StudySpeechStatus.NO_POLISH_VOICE)
                return
            }
            speaker.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String) {
                    main.post { if (isActive(utteranceId)) status = StudySpeechStatus.SPEAKING }
                }

                override fun onDone(utteranceId: String) {
                    main.post {
                        if (isActive(utteranceId) && lastUtterance == utteranceId) stop()
                    }
                }

                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(utteranceId: String) {
                    main.post { if (isActive(utteranceId)) unavailable(StudySpeechStatus.FAILED) }
                }

                override fun onError(utteranceId: String, errorCode: Int) {
                    main.post { if (isActive(utteranceId)) unavailable(StudySpeechStatus.FAILED) }
                }

                override fun onStop(utteranceId: String, interrupted: Boolean) {
                    main.post { if (isActive(utteranceId)) stop() }
                }
            })
            ready = true
            enqueue()
        } catch (_: RuntimeException) {
            unavailable(StudySpeechStatus.FAILED)
        }
    }

    private fun enqueue() {
        val speaker = engine ?: return
        val speech = request ?: return
        val parts = splitStudySpeech(speech.text, TextToSpeech.getMaxSpeechInputLength())
        val prefix = "zdajko-${++nextId}-"
        activePrefix = prefix
        lastUtterance = prefix + parts.lastIndex
        if (parts.isEmpty() || speaker.setSpeechRate(speech.rate.speed) != TextToSpeech.SUCCESS) {
            unavailable(StudySpeechStatus.FAILED)
            return
        }
        parts.forEachIndexed { index, text ->
            val queue = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (speaker.speak(text, queue, null, prefix + index) != TextToSpeech.SUCCESS) {
                unavailable(StudySpeechStatus.FAILED)
                return
            }
        }
    }

    private fun isActive(id: String) = !closed && activePrefix?.let(id::startsWith) == true

    private fun unavailable(problem: StudySpeechStatus) {
        stop()
        engine?.shutdown()
        engine = null
        ready = false
        status = problem
    }
}

private fun Voice.isPolishOffline() = locale.language == "pl" && !isNetworkConnectionRequired &&
    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features.orEmpty()
