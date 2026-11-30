package com.flowstate.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput

/** Gentle tactile scale feedback for buttons, enabled by the animations setting. */
@Composable
fun Modifier.pressable(scale: Float = 0.96f): Modifier {
    val enabled = LocalUiPrefs.current.animations
    if (!enabled) return this
    var pressed by remember { mutableStateOf(false) }
    val value by animateFloatAsState(
        targetValue = if (pressed) scale else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 450f),
        label = "press"
    )
    return this.graphicsLayer(scaleX = value, scaleY = value)
        .pointerInput(Unit) {
            detectTapGestures(onPress = {
                pressed = true
                try {
                    awaitRelease()
                } finally {
                    pressed = false
                }
            })
        }
}

/** Optional decorative animated backdrop (bubbles). */
@Composable
fun AnimatedBackground(enabled: Boolean) {
    if (!enabled) return
    val tint = LocalAppPalette.current.primary
    val transition = rememberInfiniteTransition(label = "backdrop")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "backdrop-phase"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val seeds = listOf(
            Triple(0.12f, 0.18f, 0.10f),
            Triple(0.78f, 0.28f, 0.07f),
            Triple(0.35f, 0.72f, 0.09f),
            Triple(0.88f, 0.84f, 0.06f)
        )
        seeds.forEachIndexed { index, (x, y, radius) ->
            val shift = if (index % 2 == 0) phase else 1f - phase
            drawCircle(
                color = tint.copy(alpha = 0.06f),
                radius = radius * w,
                center = Offset((x + shift * 0.03f) * w, (y - shift * 0.04f) * h)
            )
        }
    }
}
