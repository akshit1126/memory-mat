package com.memorymat.app.ui.components

import android.graphics.Paint as AndroidPaint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.memorymat.app.ui.theme.GoogleSansFontFamily
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.random.Random

/**
 * Allowed Material 3 Expressive sticker shapes for calendar days.
 * Strictly excludes Heart, PixelTriangle, Boom (and SoftBoom), and Fan.
 */
private val CalendarStickerShapes: List<RoundedPolygon> = listOf(
    MaterialShapes.Circle,
    MaterialShapes.Square,
    MaterialShapes.Arch,
    MaterialShapes.SemiCircle,
    MaterialShapes.Oval,
    MaterialShapes.Pill,
    MaterialShapes.Pentagon,
    MaterialShapes.Gem,
    MaterialShapes.Sunny,
    MaterialShapes.VerySunny,
    MaterialShapes.Cookie4Sided,
    MaterialShapes.Cookie6Sided,
    MaterialShapes.Cookie7Sided,
    MaterialShapes.Cookie9Sided,
    MaterialShapes.Cookie12Sided,
    MaterialShapes.Ghostish,
    MaterialShapes.Clover4Leaf,
    MaterialShapes.Clover8Leaf,
    MaterialShapes.Burst,
    MaterialShapes.SoftBurst,
    MaterialShapes.Flower,
    MaterialShapes.Puffy,
    MaterialShapes.PuffyDiamond,
    MaterialShapes.PixelCircle,
    MaterialShapes.Bun,
    MaterialShapes.ClamShell,
    MaterialShapes.Diamond,
)

/**
 * Curated matte stationery vinyl/paper sticker tones that read cleanly across
 * Emerald, Terracotta, and Blueprint cutting mats.
 */
private val StickerPalette: List<Color> = listOf(
    Color(0xFFF6F2E7), // Warm parchment cream
    Color(0xFFF4E4B4), // Soft butter paper
    Color(0xFFF1CAB8), // Blush clay
    Color(0xFFCDE7D8), // Mint chalk
    Color(0xFFC9DFF2), // Sky stationery
    Color(0xFFE2D6F0), // Soft lilac paper
    Color(0xFFF3D8B8), // Apricot kraft
)

private val StickerBackingWhite = Color(0xFFFAFBF9)
private val StickerInkColor = Color(0xFF1D2421)

private data class DayStickerSpec(
    val day: Int,
    val polygon: RoundedPolygon,
    val centerNormX: Float,
    val centerNormY: Float,
    val fillColor: Color,
    val rotationDeg: Float,
    val offsetFractionX: Float,
    val offsetFractionY: Float,
)

private fun generateDayStickers(
    dayCount: Int,
    seed: Int,
): List<DayStickerSpec> {
    val rng = Random(seed)
    val shapeBag = mutableListOf<RoundedPolygon>()
    var lastShape: RoundedPolygon? = null
    var lastColor: Color? = null

    return List(dayCount) { index ->
        if (shapeBag.isEmpty()) {
            shapeBag.addAll(CalendarStickerShapes.shuffled(rng))
        }
        var pickedShape = shapeBag.removeAt(shapeBag.lastIndex)
        if (pickedShape === lastShape && shapeBag.isNotEmpty()) {
            val swap = shapeBag.removeAt(0)
            shapeBag.add(pickedShape)
            pickedShape = swap
        }
        lastShape = pickedShape

        var pickedColor = StickerPalette[rng.nextInt(StickerPalette.size)]
        if (pickedColor == lastColor) {
            pickedColor = StickerPalette[(StickerPalette.indexOf(pickedColor) + 1 + rng.nextInt(StickerPalette.size - 1)) % StickerPalette.size]
        }
        lastColor = pickedColor

        val bounds = pickedShape.calculateBounds()
        val normCx = (bounds[0] + bounds[2]) * 0.5f
        val normCy = (bounds[1] + bounds[3]) * 0.5f

        DayStickerSpec(
            day = index + 1,
            polygon = pickedShape,
            centerNormX = normCx,
            centerNormY = normCy,
            fillColor = pickedColor,
            rotationDeg = (rng.nextFloat() - 0.5f) * 14f,
            offsetFractionX = (rng.nextFloat() - 0.5f) * 0.055f,
            offsetFractionY = (rng.nextFloat() - 0.5f) * 0.055f,
        )
    }
}

private data class PreparedDaySticker(
    val spec: DayStickerSpec,
    val baseCenterX: Float,
    val baseCenterY: Float,
    val unitPath: Path,
    val labelLayout: TextLayoutResult,
)

/**
 * Renders 31 calendar day blocks as tactile die-cut Material 3 Expressive stickers placed directly
 * onto the cutting mat's major blocks, starting at the 3rd block of the 3rd row from the top
 * (`row = 2, col = 2`).
 *
 * At rest, all stickers blit from a single cached offscreen GPU [GraphicsLayer]. When a color
 * wave passes across the mat, each sticker individually lifts off the mat with separated shadow,
 * buoyant tilt, and radial nudge before settling smoothly back down behind the wave.
 */
@Composable
fun CalendarStickerLayer(
    matBounds: CuttingMatBounds?,
    modifier: Modifier = Modifier,
    rippleOrigin: Offset = Offset.Zero,
    rippleProgress: () -> Float = { 1f },
    dayCount: Int = 31,
    startRowIndex: Int = 2,
    startColIndex: Int = 2,
    seed: Int = 202611,
) {
    if (matBounds == null) return

    val textMeasurer = rememberTextMeasurer()
    val stickers = remember(dayCount, seed) {
        generateDayStickers(dayCount = dayCount, seed = seed)
    }

    val stickerLayer = rememberGraphicsLayer().apply {
        compositingStrategy = CompositingStrategy.Offscreen
    }

    val dayTextStyle = remember {
        TextStyle(
            color = StickerInkColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = GoogleSansFontFamily,
            fontFeatureSettings = "tnum",
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val cellSize = matBounds.cellSize
                val cols = matBounds.columns
                val rows = matBounds.rows
                val totalCells = cols * rows
                val startLinearIndex = startRowIndex * cols + startColIndex

                val stickerDiameter = cellSize * 0.75f
                val dieCutBorderWidth = 2.2.dp.toPx()
                val baseShadowRadius = 4.dp.toPx()
                val baseShadowOffsetX = 0.6.dp.toPx()
                val baseShadowOffsetY = 2.dp.toPx()
                val liftShadowRadiusExtra = 14.dp.toPx()
                val liftShadowOffsetYExtra = 15.dp.toPx()
                val liftShadowOffsetXExtra = 4.5.dp.toPx()
                val paperVerticalLiftPx = 7.dp.toPx()
                val waveNudgeMaxPx = 4.5.dp.toPx()

                // Pre-build normalized paths & pre-measure text layouts once (zero per-frame allocs)
                val preparedStickers = buildList {
                    stickers.forEachIndexed { idx, spec ->
                        val cellIndex = startLinearIndex + idx
                        if (cellIndex < 0 || cellIndex >= totalCells) return@forEachIndexed

                        val row = cellIndex / cols
                        val col = cellIndex % cols

                        val baseCenterX = matBounds.left + (col + 0.5f) * cellSize +
                            spec.offsetFractionX * cellSize
                        val baseCenterY = matBounds.top + (row + 0.5f) * cellSize +
                            spec.offsetFractionY * cellSize

                        val unitPath = Path().also {
                            Morph(spec.polygon, spec.polygon).toPath(progress = 0f, path = it)
                        }
                        val labelLayout = textMeasurer.measure(
                            text = spec.day.toString(),
                            style = dayTextStyle,
                        )
                        add(
                            PreparedDaySticker(
                                spec = spec,
                                baseCenterX = baseCenterX,
                                baseCenterY = baseCenterY,
                                unitPath = unitPath,
                                labelLayout = labelLayout,
                            ),
                        )
                    }
                }

                val shadowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                    style = AndroidPaint.Style.FILL
                }
                val workPath = Path()
                val workMatrix = Matrix()

                // Record resting stickers once into offscreen GPU texture
                stickerLayer.record {
                    preparedStickers.forEach { item ->
                        drawPreparedSticker(
                            item = item,
                            centerX = item.baseCenterX,
                            centerY = item.baseCenterY,
                            diameter = stickerDiameter,
                            scaleFactor = 1f,
                            tiltSquashX = 1f,
                            rotationDeg = item.spec.rotationDeg,
                            liftAmount = 0f,
                            dieCutBorderWidth = dieCutBorderWidth,
                            shadowPaint = shadowPaint,
                            shadowRadius = baseShadowRadius,
                            shadowOffsetX = baseShadowOffsetX,
                            shadowOffsetY = baseShadowOffsetY,
                            shadowAlpha = 0.28f,
                            workPath = workPath,
                            workMatrix = workMatrix,
                        )
                    }
                }

                val farthestX = max(rippleOrigin.x, size.width - rippleOrigin.x)
                val farthestY = max(rippleOrigin.y, size.height - rippleOrigin.y)
                val maxRadius = hypot(farthestX, farthestY).coerceAtLeast(1f)

                onDrawBehind {
                    val progress = rippleProgress().coerceIn(0f, 1f)
                    if (progress <= 0.001f || progress >= 0.999f) {
                        drawLayer(stickerLayer)
                        return@onDrawBehind
                    }

                    // Synced to CuttingMatBackground & SPACE_WAVE_RIPPLE_AGSL wave front
                    val waveFront = progress * 1.60f - 0.18f
                    // Gentle fade-in at start & clean fade-out only at the very tail (after all stickers landed)
                    val startFade = (progress / 0.06f).coerceIn(0f, 1f)
                    val endFade = ((1f - progress) / 0.08f).coerceIn(0f, 1f)
                    val envelopeFade = startFade * endFade

                    preparedStickers.forEach { item ->
                        val dx = item.baseCenterX - rippleOrigin.x
                        val dy = item.baseCenterY - rippleOrigin.y
                        val distPx = hypot(dx, dy)
                        val dirX = if (distPx > 0.001f) dx / distPx else 0.707f
                        val dirY = if (distPx > 0.001f) dy / distPx else -0.707f
                        val distNorm = distPx / maxRadius
                        val signedDist = distNorm - waveFront

                        // Asymmetric paper-sticker physics:
                        // Crisp rise as the wave slips under the sticker, then a slow airy buoyant settle.
                        val sigma = if (signedDist > 0f) 0.095f else 0.235f
                        val rawLift = exp(-((signedDist / sigma) * (signedDist / sigma)))
                        val lift = (rawLift * envelopeFade).coerceIn(0f, 1f)

                        // Smooth ease-out curve for paper floating height
                        val liftSoft = lift * lift * (3f - 2f * lift)

                        val dynamicScale = 1f + liftSoft * 0.20f
                        val dynamicDiameter = stickerDiameter * dynamicScale

                        // Subtle 2.5D paper tilt foreshortening as the edge catches the wave
                        val tiltSquashX = 1f - liftSoft * 0.045f

                        // Sticker floats visibly upward off the mat + rides a gentle radial push
                        val cx = item.baseCenterX + dirX * (liftSoft * waveNudgeMaxPx)
                        val cy = item.baseCenterY + dirY * (liftSoft * waveNudgeMaxPx) -
                            (liftSoft * paperVerticalLiftPx)

                        // Gentle buoyant tilt forward on lift, then slowly leveling back as it settles
                        val tiltPhase = if (signedDist > 0f) {
                            (signedDist / 0.11f).coerceIn(0f, 1f)
                        } else {
                            (signedDist / 0.22f).coerceIn(-1f, 0f)
                        }
                        val rockDeg = -tiltPhase * lift * 10.5f
                        val dynamicRotation = item.spec.rotationDeg + rockDeg

                        // Deeply separated, diffused drop shadow creates unmistakable air gap under floating paper
                        val shadowRadius = baseShadowRadius + liftShadowRadiusExtra * liftSoft
                        val shadowOffsetX = baseShadowOffsetX + dirX * liftShadowOffsetXExtra * liftSoft
                        val shadowOffsetY = baseShadowOffsetY + liftShadowOffsetYExtra * liftSoft
                        val shadowAlpha = 0.28f + 0.10f * liftSoft

                        drawPreparedSticker(
                            item = item,
                            centerX = cx,
                            centerY = cy,
                            diameter = dynamicDiameter,
                            scaleFactor = dynamicScale,
                            tiltSquashX = tiltSquashX,
                            rotationDeg = dynamicRotation,
                            liftAmount = liftSoft,
                            dieCutBorderWidth = dieCutBorderWidth * (1f + liftSoft * 0.12f),
                            shadowPaint = shadowPaint,
                            shadowRadius = shadowRadius,
                            shadowOffsetX = shadowOffsetX,
                            shadowOffsetY = shadowOffsetY,
                            shadowAlpha = shadowAlpha,
                            workPath = workPath,
                            workMatrix = workMatrix,
                        )
                    }
                }
            },
    )
}

private fun DrawScope.drawPreparedSticker(
    item: PreparedDaySticker,
    centerX: Float,
    centerY: Float,
    diameter: Float,
    scaleFactor: Float,
    tiltSquashX: Float,
    rotationDeg: Float,
    liftAmount: Float,
    dieCutBorderWidth: Float,
    shadowPaint: AndroidPaint,
    shadowRadius: Float,
    shadowOffsetX: Float,
    shadowOffsetY: Float,
    shadowAlpha: Float,
    workPath: Path,
    workMatrix: Matrix,
) {
    workPath.reset()
    workPath.addPath(item.unitPath)

    workMatrix.reset()
    workMatrix.translate(centerX, centerY)
    workMatrix.rotateZ(rotationDeg)
    workMatrix.scale(diameter * tiltSquashX, diameter)
    workMatrix.translate(-item.spec.centerNormX, -item.spec.centerNormY)
    workPath.transform(workMatrix)

    // Soft cast shadow lifting the die-cut sticker off the cutting mat
    drawDieCutShadow(
        path = workPath,
        paint = shadowPaint,
        shadowRadius = shadowRadius,
        offsetX = shadowOffsetX,
        offsetY = shadowOffsetY,
        shadowAlpha = shadowAlpha,
    )

    // White vinyl die-cut backing rim
    drawPath(
        path = workPath,
        color = StickerBackingWhite,
        style = Stroke(
            width = dieCutBorderWidth * 2f,
            join = StrokeJoin.Round,
        ),
    )

    // Matte stationery sticker body fill
    drawPath(
        path = workPath,
        color = item.spec.fillColor,
    )

    // Subtle paper/vinyl sheen that catches a touch more overhead light as the sticker lifts
    drawPath(
        path = workPath,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.24f + 0.20f * liftAmount),
                Color.Transparent,
                Color.Black.copy(alpha = 0.05f * (1f - liftAmount * 0.5f)),
            ),
            start = Offset(
                centerX - diameter * 0.5f,
                centerY - diameter * 0.5f,
            ),
            end = Offset(
                centerX + diameter * 0.5f,
                centerY + diameter * 0.5f,
            ),
        ),
    )

    // Crisp Google Sans day numeral rotated & scaled cleanly with the lifted sticker
    val pivot = Offset(centerX, centerY)
    withTransform({
        rotate(degrees = rotationDeg, pivot = pivot)
        scale(scaleX = scaleFactor * tiltSquashX, scaleY = scaleFactor, pivot = pivot)
    }) {
        drawText(
            textLayoutResult = item.labelLayout,
            topLeft = Offset(
                x = centerX - item.labelLayout.size.width / 2f,
                y = centerY - item.labelLayout.size.height / 2f,
            ),
        )
    }
}

private fun DrawScope.drawDieCutShadow(
    path: Path,
    paint: AndroidPaint,
    shadowRadius: Float,
    offsetX: Float,
    offsetY: Float,
    shadowAlpha: Float,
) {
    drawIntoCanvas { canvas ->
        paint.color = StickerBackingWhite.toArgb()
        paint.setShadowLayer(
            shadowRadius,
            offsetX,
            offsetY,
            Color.Black.copy(alpha = shadowAlpha).toArgb(),
        )
        canvas.nativeCanvas.drawPath(path.asAndroidPath(), paint)
        paint.clearShadowLayer()
    }
}
