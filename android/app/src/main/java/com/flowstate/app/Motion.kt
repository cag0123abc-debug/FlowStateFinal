package com.flowstate.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.PI
import kotlin.math.sin

/** Gentle tactile feedback: scale, slight tilt and dim, tuned by spring. */
@Composable
fun Modifier.pressable(scale: Float = 0.96f): Modifier {
    if (!LocalUiPrefs.current.animations) return this
    var pressed by remember { mutableStateOf(false) }
    val value by animateFloatAsState(
        targetValue = if (pressed) scale else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 420f),
        label = "press-scale"
    )
    val tilt by animateFloatAsState(
        targetValue = if (pressed) 0.6f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 420f),
        label = "press-tilt"
    )
    return this.graphicsLayer(
        scaleX = value,
        scaleY = value,
        rotationZ = tilt,
        alpha = if (pressed) 0.92f else 1f
    ).pointerInput(Unit) {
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

/** Slow floating motion, used on the home hero card. */
@Composable
fun Modifier.floatEffect(): Modifier {
    if (!LocalUiPrefs.current.animations) return this
    val transition = rememberInfiniteTransition(label = "float")
    val offset by transition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "float-offset"
    )
    return this.graphicsLayer(translationY = offset)
}

/** Staggered, theme-agnostic entrance for cards as a screen opens. */
@Composable
fun EnterCard(index: Int, content: @Composable () -> Unit) {
    if (!LocalUiPrefs.current.animations) {
        content()
        return
    }
    val duration = 420
    val delay = (index * 70).coerceAtMost(350)
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(tween(duration, delayMillis = delay)) +
            slideInVertically(
                initialOffsetY = { it / 12 },
                animationSpec = tween(duration, delayMillis = delay)
            ) +
            scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(duration, delayMillis = delay)
            )
    ) {
        content()
    }
}

/**
 * Flowing aurora backdrop built from the active theme's own colours.
 * Deliberately different from the old app's bouncing bubbles: soft, slow and
 * part of the surface rather than a separate toy animation.
 */
@Composable
fun ImmersiveBackground(enabled: Boolean) {
    if (!enabled) return
    val palette = LocalAppPalette.current
    val transition = rememberInfiniteTransition(label = "aurora")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aurora-phase"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val alpha = if (palette.dark) 0.13f else 0.07f
        val angle = phase * 2f * PI.toFloat()
        val centers = listOf(
            Offset(w * (0.20f + 0.06f * sin(angle)), h * (0.22f + 0.05f * sin(angle * 0.7f))),
            Offset(w * (0.82f - 0.05f * sin(angle * 1.1f)), h * (0.34f + 0.06f * sin(angle))),
            Offset(w * (0.42f + 0.07f * sin(angle * 0.8f)), h * (0.80f - 0.04f * sin(angle))),
            Offset(w * (0.90f - 0.04f * sin(angle * 0.6f)), h * (0.86f + 0.05f * sin(angle * 1.2f)))
        )
        val tints = listOf(palette.primary, palette.ink, palette.primary, palette.ink)
        centers.forEachIndexed { index, center ->
            val radius = w * (0.28f + 0.04f * sin(angle + index))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tints[index].copy(alpha = alpha), Color.Transparent),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
        }
    }
}
