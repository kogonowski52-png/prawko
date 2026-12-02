package pl.prawko.app.ui.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.prawko.app.data.media.openLocalMedia
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.media.StreamingMediaDataSource
import pl.prawko.app.domain.LocalMedia
import pl.prawko.app.domain.MediaRepository
import pl.prawko.app.domain.Question
import pl.prawko.app.domain.QuestionMediaType
import pl.prawko.app.domain.primaryMediaReference

@OptIn(UnstableApi::class)
@Composable
fun QuestionMediaContent(
    question: Question,
    repository: MediaRepository,
    modifier: Modifier = Modifier,
    controls: Boolean = true,
    playing: Boolean = false,
    videoStartPositionMs: Long = 0L,
    onUnavailable: () -> Unit = {},
    forExam: Boolean = false,
    onReady: () -> Unit = {},
) {
    val reference = question.primaryMediaReference ?: return
    key(question.datasetVersion, question.id, reference, repository) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            var attempt by remember { mutableIntStateOf(0) }
            key(attempt) {
                var media by remember { mutableStateOf<LocalMedia?>(null) }
                var failed by remember { mutableStateOf(false) }
                var ready by remember { mutableStateOf(false) }
                val notifyUnavailable by rememberUpdatedState(onUnavailable)
                val notifyReady by rememberUpdatedState(onReady)
                val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
                val visible = lifecycle.isAtLeast(Lifecycle.State.STARTED)

                LaunchedEffect(Unit) {
                    media = try {
                        if (forExam) repository.prepareExamMedia(question.datasetVersion, reference)
                        else repository.resolve(question.datasetVersion, reference)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: IOException) {
                        null
                    }
                    failed = media == null
                }
                LaunchedEffect(ready, failed, visible) {
                    if (ready && !failed && visible) notifyReady()
                }
                LaunchedEffect(failed) {
                    if (failed) {
                        notifyUnavailable()
                        media?.let { repository.invalidate(it) }
                    }
                }

                val resolved = media
                when {
                    failed -> MediaError(reference.type, reference.assetPath != null, forExam) { attempt++ }
                    resolved == null -> MediaLoading()
                    resolved.type == QuestionMediaType.IMAGE -> QuestionImage(
                        resolved.uri, onReady = { ready = true }, onFailure = { failed = true },
                    )
                    else -> {
                        val source = remember(resolved.uri, repository) {
                            (repository as? LocalMediaRepository)?.videoStore(resolved.uri)?.let { store ->
                                DataSource.Factory { StreamingMediaDataSource(store) }
                            }
                        }
                        QuestionVideo(
                            uri = resolved.uri,
                            controls = controls,
                            playing = playing,
                            startPositionMs = videoStartPositionMs,
                            dataSource = source,
                            onReady = { ready = true },
                            onFailure = { failed = true },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaError(type: QuestionMediaType?, canRetry: Boolean, forExam: Boolean, onRetry: () -> Unit) {
    val material = when (type) {
        QuestionMediaType.IMAGE -> "zdjęcia"
        QuestionMediaType.VIDEO -> "filmu"
        null -> "materiału"
    }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            if (canRetry) "Nie udało się wczytać $material. Sprawdź połączenie z internetem."
            else "Brak wymaganego $material — odpowiedź może zależeć od materiału.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (canRetry || forExam) TextButton(onClick = onRetry) { Text("Spróbuj ponownie") }
    }
}

@Composable
private fun MediaLoading() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 96.dp)
            .semantics { contentDescription = "Wczytywanie materiału do pytania" },
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
    }
}

private sealed interface ImageState {
    data object Loading : ImageState
    data object Failed : ImageState
    data class Ready(val bitmap: Bitmap) : ImageState
}

@Composable
private fun QuestionImage(uri: String, onReady: () -> Unit, onFailure: () -> Unit) {
    val context = LocalContext.current
    val image by produceState<ImageState>(ImageState.Loading, uri, context) {
        val bitmap = withContext(Dispatchers.IO) { decodeJpeg(context, uri) }
        value = if (bitmap == null) ImageState.Failed else ImageState.Ready(bitmap)
    }
    val reportFailure by rememberUpdatedState(onFailure)
    val reportReady by rememberUpdatedState(onReady)
    when (val displayed = image) {
        ImageState.Loading -> MediaLoading()
        ImageState.Failed -> LaunchedEffect(Unit) { reportFailure() }
        is ImageState.Ready -> {
            Image(
                bitmap = displayed.bitmap.asImageBitmap(),
                contentDescription = "Ilustracja sytuacji do pytania",
                modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
                contentScale = ContentScale.Fit,
            )
            LaunchedEffect(displayed) { reportReady() }
        }
    }
}

private fun decodeJpeg(context: Context, uri: String): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.openLocalMedia(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outMimeType != "image/jpeg") return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1_600) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.openLocalMedia(uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: return null
        val orientation = context.openLocalMedia(uri).use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
        orientBitmap(bitmap, orientation)
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }
}

private fun orientBitmap(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}
