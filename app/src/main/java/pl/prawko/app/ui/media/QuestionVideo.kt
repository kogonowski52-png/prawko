package pl.prawko.app.ui.media

import android.annotation.SuppressLint
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import pl.prawko.app.R
import pl.prawko.app.ui.components.PrawkoIcon
import pl.prawko.app.ui.components.PrawkoSymbol

@OptIn(UnstableApi::class)
@SuppressLint("InflateParams") // AndroidView measures the player with the frame's exact constraints.
@Composable
internal fun QuestionVideo(
    uri: String,
    controls: Boolean,
    playing: Boolean,
    startPositionMs: Long,
    dataSource: DataSource.Factory? = null,
    onReady: () -> Unit = {},
    onFailure: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val foreground = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val failure by rememberUpdatedState(onFailure)
    val ready by rememberUpdatedState(onReady)
    var rememberedPosition by rememberSaveable(uri) { mutableLongStateOf(0L) }
    val player = remember(context, uri, dataSource) {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            val item = MediaItem.fromUri(uri)
            val position = if (controls) rememberedPosition else startPositionMs
            if (dataSource == null) setMediaItem(item, position)
            else setMediaSource(ProgressiveMediaSource.Factory(dataSource).createMediaSource(item), position)
        }
    }
    var videoSize by remember(player) { mutableStateOf(VideoSize.UNKNOWN) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var position by remember(player) { mutableLongStateOf(rememberedPosition) }
    var playback by remember(player) { mutableIntStateOf(Player.STATE_IDLE) }
    var wantsToPlay by remember(player) { mutableStateOf(false) }
    var isPlaying by remember(player) { mutableStateOf(false) }
    var seekable by remember(player) { mutableStateOf(false) }
    var resync by remember(player) { mutableStateOf(false) }
    val ended = playback == Player.STATE_ENDED
    val active = wantsToPlay && !ended
    var controlsRequested by remember(player) { mutableStateOf(false) }
    var touchCount by remember(player) { mutableIntStateOf(0) }
    var scrubbing by remember(player) { mutableStateOf(false) }
    var scrubPosition by remember(player) { mutableFloatStateOf(0f) }
    val accessibility = LocalAccessibilityManager.current

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = failure()

            override fun onRenderedFirstFrame() = ready()

            override fun onEvents(player: Player, events: Player.Events) {
                videoSize = player.videoSize
                duration = player.duration.coerceAtLeast(0L)
                playback = player.playbackState
                wantsToPlay = player.playWhenReady
                isPlaying = player.isPlaying
                seekable = player.isCurrentMediaItemSeekable
                position = player.currentPosition
                if (controls) rememberedPosition = position
            }
        }
        player.addListener(listener)
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, controls, playing, foreground) {
        if (!foreground) {
            player.pause()
            resync = !controls
        } else if (!controls) {
            if (resync) player.seekTo(startPositionMs)
            resync = false
            player.playWhenReady = playing
        }
    }
    LaunchedEffect(player, isPlaying) {
        if (isPlaying) {
            while (true) {
                position = player.currentPosition
                if (controls) rememberedPosition = position
                delay(180)
            }
        }
    }
    LaunchedEffect(active, controlsRequested, touchCount, scrubbing) {
        if (active && controlsRequested && !scrubbing) {
            val timeout = accessibility?.calculateRecommendedTimeoutMillis(2_400L, containsControls = true) ?: 2_400L
            delay(timeout)
            controlsRequested = false
        }
    }

    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val controlsVisible = controls && (!active || controlsRequested || scrubbing)
    val frameRatio = videoSize.displayRatio()
    val screenHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val maxFrameHeight = (screenHeight * 0.48f).coerceIn(144.dp, 340.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
        val frameHeight = minOf(maxWidth / frameRatio, maxFrameHeight)
        val frameWidth = frameHeight * frameRatio
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val frameModifier = Modifier.width(frameWidth).height(frameHeight)
            Box(
                if (controls) frameModifier.clickable(
                    interactionSource = null,
                    indication = null,
                    onClickLabel = "Pokaż sterowanie filmem",
                    role = Role.Button,
                ) {
                    controlsRequested = true
                    touchCount++
                }.semantics { contentDescription = "Film do pytania" } else frameModifier,
            ) {
                AndroidView(
                    factory = { viewContext ->
                        (LayoutInflater.from(viewContext).inflate(R.layout.question_video, null) as PlayerView).apply {
                            this.player = player
                        }
                    },
                    modifier = Modifier.matchParentSize(),
                    update = { if (it.player != player) it.player = player },
                    onRelease = { it.player = null },
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                trackColor = Color.White.copy(alpha = 0.16f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            if (playback == Player.STATE_BUFFERING && !controlsVisible) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            }
            AnimatedVisibility(controlsVisible) {
                VideoControls(
                    playing = active,
                    ended = ended,
                    buffering = playback == Player.STATE_BUFFERING,
                    fraction = if (scrubbing) scrubPosition else progress,
                    canSeek = seekable && duration > 0,
                    onToggle = {
                        if (active) player.pause() else {
                            if (ended) player.seekToDefaultPosition()
                            controlsRequested = false
                            player.play()
                        }
                    },
                    onScrub = {
                        scrubbing = true
                        scrubPosition = it
                    },
                    onSeek = {
                        val seekTo = (scrubPosition * duration).toLong().coerceIn(0L, duration)
                        player.seekTo(seekTo)
                        position = seekTo
                        scrubbing = false
                        touchCount++
                    },
                )
            }
        }
    }
}

private fun VideoSize.displayRatio(): Float = if (width > 0 && height > 0) {
    (width.toFloat() * pixelWidthHeightRatio / height).takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
} else 16f / 9f

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoControls(
    playing: Boolean,
    ended: Boolean,
    buffering: Boolean,
    fraction: Float,
    canSeek: Boolean,
    onToggle: () -> Unit,
    onScrub: (Float) -> Unit,
    onSeek: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        val symbol = when {
            playing -> PrawkoSymbol.PAUSE
            ended -> PrawkoSymbol.REPLAY
            else -> PrawkoSymbol.PLAY
        }
        val label = when {
            playing -> "Wstrzymaj film"
            ended -> "Odtwórz film ponownie"
            else -> "Odtwórz film"
        }
        IconButton(onClick = onToggle, modifier = Modifier.size(48.dp)) {
            PrawkoIcon(symbol, Modifier.size(19.dp), contentDescription = label)
        }
        if (buffering) {
            CircularProgressIndicator(Modifier.size(14.dp).semantics { contentDescription = "Wczytywanie filmu" }, strokeWidth = 2.dp)
        }
        if (canSeek) {
            Slider(
                value = fraction,
                onValueChange = onScrub,
                onValueChangeFinished = onSeek,
                modifier = Modifier.weight(1f).padding(end = 14.dp).semantics { contentDescription = "Przewiń film" },
                thumb = { Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) },
                track = { SliderDefaults.Track(sliderState = it, modifier = Modifier.height(3.dp)) },
            )
        }
    }
}
