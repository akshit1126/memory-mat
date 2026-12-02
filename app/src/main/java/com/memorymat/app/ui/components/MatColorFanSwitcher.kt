package com.memorymat.app.ui.components

import android.graphics.Paint as AndroidPaint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.memorymat.app.ui.theme.MatColorScheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private data class SwatchSpec(
    val scheme: MatColorScheme,
    val angleDeg: Float,
    val polygon: RoundedPolygon,
)

private val QuarterCircleSwatches = listOf(
    SwatchSpec(
        scheme = MatColorScheme.EMERALD,
        angleDeg = 75f,
        polygon = MaterialShapes.Clover4Leaf,
    ),
    SwatchSpec(
        scheme = MatColorScheme.TERRACOTTA,
        angleDeg = 45f,
        polygon = MaterialShapes.Sunny,
    ),
    SwatchSpec(
        scheme = MatColorScheme.BLUEPRINT,
        angleDeg = 15f,
        polygon = MaterialShapes.Cookie6Sided,
    ),
)

/**
 * Bottom-left translucent Material 3 [MaterialShapes.Fan] sticker nested inside the cutting mat's
 * outer border. Long-pressing blooms 3 M3 Expressive shape swatches equally across the quarter
 * circle; dragging to a swatch and releasing collapses the shapes back into the fan before
 * invoking [onSchemeCommitted] to spread the ink ripple across the mat.
 */
@Composable
fun MatColorFanSwitcher(
    matBounds: CuttingMatBounds?,
    currentScheme: MatColorScheme,
    onSchemeCommitted: (scheme: MatColorScheme, origin: Offset) -> Unit,
    modifier: Modifier = Modifier,
    onExpandedChanged: (Boolean) -> Unit = {},
) {
    if (matBounds == null) return

    val density = LocalDensity.current
    val haptics = rememberMatHaptics()
    val scope = rememberCoroutineScope()
    val motionScheme = MaterialTheme.motionScheme

    val latestBounds by rememberUpdatedState(matBounds)
    val latestScheme by rememberUpdatedState(currentScheme)
    val latestOnCommit by rememberUpdatedState(onSchemeCommitted)
    val latestOnExpandedChanged by rememberUpdatedState(onExpandedChanged)

    val fanInsetPx = with(density) { 8.dp.toPx() }
    val fanSizePx = with(density) { 46.dp.toPx() }
    val touchPaddingPx = with(density) { 14.dp.toPx() }
    val arcRadiusPx = with(density) { 118.dp.toPx() }
    val swatchBaseSizePx = with(density) { 46.dp.toPx() }
    val cancelRadiusPx = with(density) { 42.dp.toPx() }
    val hoverOutwardBoostPx = with(density) { 11.dp.toPx() }

    var isPressingFan by remember { mutableStateOf(false) }
    var isExpanded by remember { mutableStateOf(false) }
    var hoveredScheme by remember { mutableStateOf<MatColorScheme?>(null) }

    LaunchedEffect(isExpanded) {
        latestOnExpandedChanged(isExpanded)
    }

    // M3 Expressive springs for fan sticker feedback
    val fanScale by animateFloatAsState(
        targetValue = when {
            isExpanded -> 1.07f
            isPressingFan -> 0.90f
            else -> 1f
        },
        animationSpec = motionScheme.fastSpatialSpec(),
        label = "fanScale",
    )
    val fanCommitPulse = remember { Animatable(1f) }

    // Staggered M3 Expressive bloom progress & hover spring states per swatch
    val bloomProgresses = remember { List(QuarterCircleSwatches.size) { Animatable(0f) } }
    val hoverScales = remember { List(QuarterCircleSwatches.size) { Animatable(0f) } }
    val hoverRotations = remember { List(QuarterCircleSwatches.size) { Animatable(0f) } }

    LaunchedEffect(isExpanded) {
        val bloomSpec = motionScheme.defaultSpatialSpec<Float>()
        val collapseSpec = motionScheme.fastSpatialSpec<Float>()
        QuarterCircleSwatches.indices.forEach { index ->
            launch {
                if (isExpanded) {
                    delay(index * 36L)
                    bloomProgresses[index].animateTo(1f, animationSpec = bloomSpec)
                } else {
                    delay((QuarterCircleSwatches.lastIndex - index) * 20L)
                    bloomProgresses[index].animateTo(0f, animationSpec = collapseSpec)
                }
            }
        }
    }

    LaunchedEffect(hoveredScheme, isExpanded) {
        val spatialSpec = motionScheme.fastSpatialSpec<Float>()
        QuarterCircleSwatches.forEachIndexed { index, spec ->
            val isHovered = isExpanded && hoveredScheme == spec.scheme
            val anotherHovered = isExpanded && hoveredScheme != null && !isHovered
            val targetHoverLevel = when {
                isHovered -> 1f
                anotherHovered -> -0.35f
                else -> 0f
            }
            launch { hoverScales[index].animateTo(targetHoverLevel, animationSpec = spatialSpec) }
            launch {
                hoverRotations[index].animateTo(
                    targetValue = if (isHovered) 36f else 0f,
                    animationSpec = spatialSpec,
                )
            }
        }
    }

    val fanMorph = remember { Morph(MaterialShapes.Fan, MaterialShapes.Fan) }
    val swatchMorphs = remember {
        QuarterCircleSwatches.map { Morph(it.polygon, it.polygon) }
    }
    val reusablePath = remember { Path() }
    val reusableMatrix = remember { Matrix() }

    val shadowPaint = remember {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            style = AndroidPaint.Style.FILL
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val longPressMillis = 240L
                val cancelSlopPx = viewConfiguration.touchSlop * 2f

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val b = latestBounds
                    val fanLeft = b.left + fanInsetPx
                    val fanBottom = b.bottom - fanInsetPx
                    val fanTop = fanBottom - fanSizePx
                    val fanRight = fanLeft + fanSizePx

                    // Ignore touches outside the bottom-left fan sticker hit target
                    val inFanHitBox = down.position.x in (fanLeft - touchPaddingPx)..(fanRight + touchPaddingPx) &&
                        down.position.y in (fanTop - touchPaddingPx)..(fanBottom + touchPaddingPx)
                    if (!inFanHitBox) return@awaitEachGesture

                    down.consume()
                    isPressingFan = true
                    haptics.pressDown()

                    val downPosition = down.position
                    var longPressTriggered = false
                    var pointerActive = true

                    // Wait for long-press while monitoring early release or premature drag-out
                    val longPressWaitResult = withTimeoutOrNull(longPressMillis) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                pointerActive = false
                                break
                            }
                            if ((change.position - downPosition).getDistance() > cancelSlopPx) {
                                pointerActive = false
                                break
                            }
                            change.consume()
                        }
                    }

                    if (longPressWaitResult == null && pointerActive) {
                        longPressTriggered = true
                        isExpanded = true
                        haptics.longPressBloom()
                    } else {
                        isPressingFan = false
                        return@awaitEachGesture
                    }

                    val pivotX = fanLeft
                    val pivotY = fanBottom
                    var lastHovered: MatColorScheme? = null

                    // Keep shapes open as long as user holds & drags across the quarter circle
                    while (longPressTriggered) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) {
                            break
                        }
                        change.consume()

                        val dx = change.position.x - pivotX
                        val dy = pivotY - change.position.y
                        val dist = hypot(dx, dy)

                        val newHovered = if (dist < cancelRadiusPx) {
                            null
                        } else {
                            val angleDeg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                            if (angleDeg in -20f..110f) {
                                when {
                                    angleDeg >= 60f -> MatColorScheme.EMERALD
                                    angleDeg >= 30f -> MatColorScheme.TERRACOTTA
                                    else -> MatColorScheme.BLUEPRINT
                                }
                            } else {
                                null
                            }
                        }

                        if (newHovered != lastHovered) {
                            lastHovered = newHovered
                            hoveredScheme = newHovered
                            if (newHovered != null) {
                                haptics.swatchTick()
                            } else {
                                haptics.cancelTick()
                            }
                        }
                    }

                    // Finger released: collapse shapes back into fan first, then launch ink ripple
                    val chosen = lastHovered
                    hoveredScheme = null
                    isExpanded = false
                    isPressingFan = false

                    if (chosen != null && chosen != latestScheme) {
                        haptics.confirmSelect()
                        val rippleOrigin = Offset(fanLeft + fanSizePx * 0.25f, fanBottom - fanSizePx * 0.25f)
                        scope.launch {
                            // Let the 3 shapes visibly collapse back into the fan before ink blooms
                            delay(190L)
                            haptics.inkRippleLaunch()
                            latestOnCommit(chosen, rippleOrigin)
                            // Tactile settle pulse on the fan sticker as ink launches outward
                            fanCommitPulse.snapTo(0.88f)
                            fanCommitPulse.animateTo(1f, animationSpec = motionScheme.fastSpatialSpec())
                        }
                    } else {
                        haptics.dismiss()
                    }
                }
            },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(),
        ) {
            val fanLeft = matBounds.left + fanInsetPx
            val fanBottom = matBounds.bottom - fanInsetPx
            val fanTop = fanBottom - fanSizePx
            val fanCenterX = fanLeft + fanSizePx / 2f
            val fanCenterY = fanTop + fanSizePx / 2f

            // Draw the 3 quarter-circle M3 color shapes behind the fan sticker when blooming/collapsing
            QuarterCircleSwatches.forEachIndexed { index, spec ->
                val bloom = bloomProgresses[index].value
                if (bloom <= 0.01f) return@forEachIndexed

                val hoverLevel = hoverScales[index].value
                val clampedBloom = bloom.coerceAtLeast(0f)
                val rad = spec.angleDeg * PI / 180.0
                val outwardBoost = hoverLevel.coerceAtLeast(0f) * hoverOutwardBoostPx
                val radius = arcRadiusPx * clampedBloom + outwardBoost

                val targetX = fanLeft + (cos(rad) * radius).toFloat()
                val targetY = fanBottom - (sin(rad) * radius).toFloat()
                val sx = fanCenterX + (targetX - fanCenterX) * clampedBloom
                val sy = fanCenterY + (targetY - fanCenterY) * clampedBloom

                val scale = (0.20f + 0.80f * clampedBloom) * (1f + hoverLevel * 0.28f)
                val diameter = (swatchBaseSizePx * scale).coerceAtLeast(1f)
                val rotation = -38f * (1f - clampedBloom) + hoverRotations[index].value
                val alpha = (clampedBloom * 1.35f).coerceIn(0f, 1f) *
                    (if (hoverLevel < 0f) 0.88f else 1f)

                reusablePath.reset()
                swatchMorphs[index].toPath(
                    progress = 0f,
                    path = reusablePath,
                )
                reusableMatrix.reset()
                reusableMatrix.translate(sx, sy)
                reusableMatrix.rotateZ(rotation)
                reusableMatrix.scale(diameter, diameter)
                reusableMatrix.translate(-0.5f, -0.5f)
                reusablePath.transform(reusableMatrix)

                val isHovered = hoveredScheme == spec.scheme
                val isCurrent = currentScheme == spec.scheme

                // Soft sticker shadow beneath each blooming M3 shape
                drawStickerShadow(
                    path = reusablePath,
                    paint = shadowPaint,
                    shadowRadius = (if (isHovered) 10.dp else 5.dp).toPx(),
                    offsetY = (if (isHovered) 4.dp else 2.dp).toPx(),
                    shadowAlpha = (if (isHovered) 0.34f else 0.24f) * alpha,
                )

                // Rich solid mat swatch color
                drawPath(
                    path = reusablePath,
                    color = spec.scheme.matColor.copy(alpha = alpha),
                )

                // Clean sticker border (brightens & thickens when hovered)
                drawPath(
                    path = reusablePath,
                    color = spec.scheme.inkColor.copy(
                        alpha = (if (isHovered) 1f else 0.82f) * alpha,
                    ),
                    style = Stroke(width = (if (isHovered) 2.4.dp else 1.4.dp).toPx()),
                )

                // Subtle center indicator dot on whichever color scheme is currently active
                if (isCurrent) {
                    drawCircle(
                        color = spec.scheme.inkColor.copy(alpha = 0.90f * alpha),
                        radius = 3.2.dp.toPx() * clampedBloom,
                        center = Offset(sx, sy),
                    )
                }
            }

            // Draw the bottom-left translucent Material 3 Fan sticker anchored inside the mat box
            val combinedFanScale = fanScale * fanCommitPulse.value
            val scaledFanSize = fanSizePx * combinedFanScale
            // Anchor scaling to the bottom-left corner (fanLeft, fanBottom) so the sticker stays flush in the corner
            val anchorX = fanLeft + scaledFanSize / 2f
            val anchorY = fanBottom - scaledFanSize / 2f

            reusablePath.reset()
            fanMorph.toPath(progress = 0f, path = reusablePath)
            reusableMatrix.reset()
            reusableMatrix.translate(anchorX, anchorY)
            reusableMatrix.scale(scaledFanSize, scaledFanSize)
            reusableMatrix.translate(-0.5f, -0.5f)
            reusablePath.transform(reusableMatrix)

            // Slight soft sticker drop shadow beneath the translucent fan
            drawStickerShadow(
                path = reusablePath,
                paint = shadowPaint,
                shadowRadius = (if (isExpanded) 7.dp else 4.dp).toPx(),
                offsetY = (if (isExpanded) 2.5.dp else 1.5.dp).toPx(),
                shadowAlpha = if (isExpanded) 0.28f else 0.20f,
            )

            // See-through sticker tint: lets the actual grained cutting mat & grid show right through
            drawPath(
                path = reusablePath,
                color = currentScheme.matColor.copy(alpha = if (isExpanded) 0.34f else 0.22f),
            )
            // Subtle vinyl-sticker surface lift highlight
            drawPath(
                path = reusablePath,
                color = Color.White.copy(alpha = if (isExpanded) 0.14f else 0.08f),
            )
            // Simple crisp border matching the mat's ink
            drawPath(
                path = reusablePath,
                color = currentScheme.inkColor.copy(alpha = if (isExpanded || isPressingFan) 0.96f else 0.78f),
                style = Stroke(width = (if (isExpanded) 1.65.dp else 1.35.dp).toPx()),
            )
        }
    }
}

private fun DrawScope.drawStickerShadow(
    path: Path,
    paint: AndroidPaint,
    shadowRadius: Float,
    offsetY: Float,
    shadowAlpha: Float,
) {
    if (shadowAlpha <= 0.005f) return
    // Clip out the shape interior so only the soft outer drop shadow falls onto the mat
    // (keeps translucent/see-through stickers crystal clear inside while casting a real shadow).
    clipPath(path = path, clipOp = ClipOp.Difference) {
        drawIntoCanvas { canvas ->
            paint.color = android.graphics.Color.BLACK
            paint.setShadowLayer(
                shadowRadius,
                0f,
                offsetY,
                Color.Black.copy(alpha = shadowAlpha).toArgb(),
            )
            canvas.nativeCanvas.drawPath(path.asAndroidPath(), paint)
            paint.clearShadowLayer()
        }
    }
}
