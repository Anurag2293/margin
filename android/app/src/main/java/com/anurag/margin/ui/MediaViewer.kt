package com.anurag.margin.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.anurag.margin.Connection
import com.anurag.margin.MediaKind
import com.anurag.margin.PostMedia
import com.anurag.margin.Viewer
import com.anurag.margin.sizedPhoto
import kotlinx.coroutines.launch
import net.engawapg.lib.zoomable.rememberZoomState
import net.engawapg.lib.zoomable.zoomable
import kotlin.math.abs

/** Full-screen pictures and videos. Swipe between them, pinch to zoom, and drag away to close. */
@Composable
fun MediaViewer(viewer: Viewer, connection: Connection, onClose: () -> Unit) {
    val media = viewer.post.media
    val pager = rememberPagerState(viewer.index) { media.size }
    val scope = rememberCoroutineScope()
    val shown = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    var height by remember { mutableStateOf(1f) }
    var zoomed by remember { mutableStateOf(false) }

    fun close() {
        scope.launch {
            shown.animateTo(0f)
            onClose()
        }
    }
    LaunchedEffect(Unit) { shown.animateTo(1f) }
    BackHandler(onBack = ::close)
    LightStatusIcons()

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { height = size.height }
            .background(Color.Black.copy(alpha = shown.value * (1f - (abs(drag.value) / height).coerceAtMost(0.7f))))
            .draggable(
                orientation = Orientation.Vertical,
                enabled = !zoomed,
                state = rememberDraggableState { delta -> scope.launch { drag.snapTo(drag.value + delta) } },
                onDragStopped = { velocity ->
                    if (abs(drag.value) > height * 0.15f || abs(velocity) > 2_000f) {
                        launch { drag.animateTo(if (drag.value + velocity * 0.1f < 0) -height else height) }
                        close()
                    } else {
                        drag.animateTo(0f)
                    }
                },
            ),
    ) {
        HorizontalPager(
            pager,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationY = drag.value
                alpha = shown.value
                val scale = 0.92f + 0.08f * shown.value
                scaleX = scale
                scaleY = scale
            },
            userScrollEnabled = !zoomed,
            pageSpacing = 16.dp,
        ) { page ->
            val item = media[page]
            if (item.kind == MediaKind.PHOTO || item.video == null) {
                Photo(item, connection) { if (page == pager.currentPage) zoomed = it }
            } else {
                Video(item, connection, playing = page == pager.currentPage)
            }
        }
        LaunchedEffect(pager.currentPage) { zoomed = false }
        TapIcon(
            Icons.Filled.Close, "Close", 24.dp, Color.White,
            Modifier.statusBarsPadding().padding(8.dp).size(44.dp).graphicsLayer { alpha = shown.value }, ::close,
        )
        if (media.size > 1) {
            Text(
                "${pager.currentPage + 1}/${media.size}",
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 20.dp).graphicsLayer { alpha = shown.value },
            )
        }
    }
}

@Composable
private fun Photo(media: PostMedia, connection: Connection, onZoom: (Boolean) -> Unit) {
    val url = media.image ?: return
    val zoom = rememberZoomState(maxScale = 5f)
    LaunchedEffect(zoom.scale > 1.01f) { onZoom(zoom.scale > 1.01f) }
    val preview = connection.media(sizedPhoto(url, "medium"))
    AsyncImage(
        ImageRequest.Builder(LocalPlatformContext.current)
            .data(connection.media(sizedPhoto(url, "large")))
            .placeholderMemoryCacheKey(preview)
            .build(),
        contentDescription = media.alt ?: "Photo",
        contentScale = ContentScale.Fit,
        onSuccess = { zoom.setContentSize(it.painter.intrinsicSize) },
        modifier = Modifier.fillMaxSize().zoomable(zoom),
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun Video(media: PostMedia, connection: Connection, playing: Boolean) {
    val context = LocalContext.current
    val gif = media.kind == MediaKind.GIF
    var failed by remember { mutableStateOf(false) }
    val player = remember {
        val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(mapOf("Authorization" to "Bearer ${connection.key}"))
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), !gif)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                if (gif) {
                    repeatMode = Player.REPEAT_MODE_ONE
                    volume = 0f
                }
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        failed = true
                    }
                })
                setMediaItem(MediaItem.fromUri(connection.media(media.video!!)))
                prepare()
            }
    }
    LaunchedEffect(playing) { player.playWhenReady = playing }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    DisposableEffect(Unit) { onDispose { player.release() } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    this.player = player
                    useController = !gif
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    keepScreenOn = true
                }
            },
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        )
        if (failed) Text("This video could not be played.", color = Color.White, fontSize = 15.sp)
    }
}

/** The viewer is black in both themes, so the status bar icons turn white while it is open. */
@Composable
private fun LightStatusIcons() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val before = bars?.isAppearanceLightStatusBars
        bars?.isAppearanceLightStatusBars = false
        onDispose { if (before != null) bars.isAppearanceLightStatusBars = before }
    }
}
