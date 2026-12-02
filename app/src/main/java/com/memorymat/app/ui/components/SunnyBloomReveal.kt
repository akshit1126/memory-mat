package com.memorymat.app.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.memorymat.app.ui.theme.CuttingMatGreenBase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

private val BloomRevealEasing = CubicBezierEasing(0.32f, 0.0f, 0.18f, 1.0f)

/**
 * Material 3 Expressive launch reveal that seamlessly hands off from Android's system splash
 * screen: [MaterialShapes.VerySunny] performs a springy anticipation spin, then blooms outward
 * past all four corners as a rotating sunny-shaped aperture unveiling the live cutting mat.
 *
 * Unmounts its overlay completely upon completion for zero steady-state overhead.
 */
@Composable
fun SunnyBloomRevealContainer(
    readyToReveal: Boolean,
    initialIconDiameterPx: Float?,
    modifier: Modifier = Modifier,
    skipReveal: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    val animationsEnabled = remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
        scale > 0f
    }

    var revealFinished by remember { mutableStateOf(skipReveal || !animationsEnabled) }
    var bloomStarted by remember { mutableStateOf(false) }
    var fallbackReady by remember { mutableStateOf(false) }

    // Safety net: if OS skipped splash handoff on a warm launch, still proceed after a brief moment
    LaunchedEffect(readyToReveal, revealFinished) {
        if (!readyToReveal && !revealFinished) {
            delay(350L)
            fallbackReady = true
        }
    }
    val effectiveReady = readyToReveal || fallbackReady

    val motionScheme = MaterialTheme.motionScheme
    val anticipationScale = remember { Animatable(1f) }
    val bloomProgress = remember { Animatable(0f) }
    val sunnyRotation = remember { Animatable(0f) }
    val sunnyMorphProgress = remember { Animatable(0f) }
    val emblemFillAlpha = remember { Animatable(1f) }
    val bloomRimAlpha = remember { Animatable(0f) }
    val contentScale = remember { Animatable(if (!skipReveal && animationsEnabled) 0.965f else 1f) }

    // Default matches Android 12+ 288dp splash icon container * (54/108) VerySunny ratio = 144dp
    val baseDiameterPx = remember(initialIconDiameterPx, density) {
        initialIconDiameterPx?.takeIf { it > 0f } ?: with(density) { 144.dp.toPx() }
    }

    LaunchedEffect(effectiveReady, animationsEnabled) {
        if (!effectiveReady || revealFinished) return@LaunchedEffect

        val fastSpatial = motionScheme.fastSpatialSpec<Float>()
        val slowSpatial = motionScheme.slowSpatialSpec<Float>()
        val fastEffects = motionScheme.fastEffectsSpec<Float>()
        val defaultEffects = motionScheme.defaultEffectsSpec<Float>()

        // Beat 1: Expressive anticipation — compact spring dip + crisp 45° sunny turn
        val anticipationScaleJob = launch {
            anticipationScale.animateTo(0.84f, animationSpec = fastSpatial)
        }
        val anticipationSpinJob = launch {
            sunnyRotation.animateTo(45f, animationSpec = fastSpatial)
        }
        delay(180L)
        anticipationScaleJob.cancel()
        anticipationSpinJob.cancel()

        // Beat 2: Continuous non-overshooting bloom sweep that clears all 4 corners cleanly
        bloomStarted = true

        val bloomJob = launch {
            bloomProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 560,
                    easing = BloomRevealEasing,
                ),
            )
        }
        val bloomSpinJob = launch {
            sunnyRotation.animateTo(
                targetValue = 135f,
                animationSpec = tween(
                    durationMillis = 560,
                    easing = BloomRevealEasing,
                ),
            )
        }
        val bloomMorphJob = launch {
            sunnyMorphProgress.animateTo(
                targetValue = 0.45f,
                animationSpec = tween(
                    durationMillis = 560,
                    easing = BloomRevealEasing,
                ),
            )
        }
        val emblemFadeJob = launch {
            emblemFillAlpha.animateTo(0f, animationSpec = fastEffects)
        }
        val rimJob = launch {
            bloomRimAlpha.animateTo(0.85f, animationSpec = fastEffects)
            delay(140L)
            bloomRimAlpha.animateTo(0f, animationSpec = defaultEffects)
        }
        val matSettleJob = launch {
            contentScale.animateTo(1f, animationSpec = slowSpatial)
        }

        bloomJob.join()
        bloomSpinJob.join()
        bloomMorphJob.join()
        emblemFadeJob.join()
        rimJob.join()
        matSettleJob.join()

        revealFinished = true
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Underlying home screen settles softly into place as the sunny mask sweeps open
        Box(
            modifier = if (revealFinished) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = contentScale.value
                        scaleX = s
                        scaleY = s
                    }
            },
        ) {
            content()
        }

        if (!revealFinished) {
            val morph = remember {
                Morph(
                    start = MaterialShapes.VerySunny,
                    end = MaterialShapes.Circle,
                )
            }
            val reusablePath = remember { Path() }
            val reusableMatrix = remember { Matrix() }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(),
            ) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val startDiameter = baseDiameterPx * anticipationScale.value
                // Guarantee the deepest VerySunny valley clears all four corners with generous margin
                val fullRevealDiameter = hypot(size.width, size.height) * 1.90f
                val t = bloomProgress.value.coerceIn(0f, 1f)
                val diameter = startDiameter + (fullRevealDiameter - startDiameter) * t

                reusablePath.reset()
                morph.toPath(
                    progress = sunnyMorphProgress.value.coerceIn(0f, 1f),
                    path = reusablePath,
                )

                // Transform normalized [0..1] MaterialShapes polygon around center (cx, cy)
                reusableMatrix.reset()
                reusableMatrix.translate(cx, cy)
                reusableMatrix.rotateZ(sunnyRotation.value)
                reusableMatrix.scale(diameter, diameter)
                reusableMatrix.translate(-0.5f, -0.5f)
                reusablePath.transform(reusableMatrix)

                if (!bloomStarted) {
                    // Solid splash cover matching OS splash background + crisp white VerySunny
                    drawRect(color = CuttingMatGreenBase, size = size)
                    drawPath(path = reusablePath, color = Color.White)
                } else {
                    // Cut a blooming rotating sunny window right out of the splash cover
                    clipPath(path = reusablePath, clipOp = ClipOp.Difference) {
                        drawRect(color = CuttingMatGreenBase, size = size)
                    }

                    val fillAlpha = emblemFillAlpha.value
                    if (fillAlpha > 0.005f) {
                        drawPath(
                            path = reusablePath,
                            color = Color.White.copy(alpha = fillAlpha),
                        )
                    }

                    val rimAlpha = bloomRimAlpha.value
                    if (rimAlpha > 0.005f) {
                        drawPath(
                            path = reusablePath,
                            color = Color.White.copy(alpha = rimAlpha),
                            style = Stroke(width = 2.5.dp.toPx()),
                        )
                    }
                }
            }
        }
    }
}
