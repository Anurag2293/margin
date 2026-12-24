package com.anurag.margin.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import com.anurag.margin.Layer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val slide = tween<Float>(280, easing = FastOutSlowInEasing)

/**
 * Opened posts slide in over the timeline, which stays composed underneath, so going back is instant and
 * lands exactly where you were. The back gesture drags the top post with your finger.
 */
@Composable
fun Layers(layers: MutableList<Layer>, base: @Composable () -> Unit, content: @Composable (Layer, onBack: () -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    fun leave(layer: Layer) {
        scope.launch {
            layer.shown.animateTo(0f, slide)
            layers.remove(layer)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxSize().under { layers.firstOrNull() }) { base() }
        layers.forEachIndexed { index, layer ->
            key(layer) {
                LaunchedEffect(layer) { if (layer.shown.value < 1f) layer.shown.animateTo(1f, slide) }
                PredictiveBackHandler(enabled = index == layers.lastIndex && layer.shown.targetValue > 0f) { events ->
                    try {
                        events.collect { layer.shown.snapTo(1f - it.progress * 0.35f) }
                        leave(layer)
                    } catch (_: CancellationException) {
                        scope.launch { layer.shown.animateTo(1f, slide) }
                    }
                }
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer { translationX = size.width * (1f - layer.shown.value) }
                        // Taps must not fall through to the list below.
                        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
                ) {
                    Box(Modifier.fillMaxSize().under { layers.getOrNull(index + 1) }) { content(layer) { leave(layer) } }
                }
            }
        }
    }
}

/** The screen below drifts left and dims as the one above covers it. */
private fun Modifier.under(above: () -> Layer?) = graphicsLayer {
    val covered = above()?.shown?.value ?: 0f
    translationX = -size.width * 0.25f * covered
    alpha = 1f - 0.4f * covered
}
