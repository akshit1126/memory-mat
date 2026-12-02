package com.memorymat.app.ui.screens

import android.content.Context
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.memorymat.app.ui.components.CalendarStickerLayer
import com.memorymat.app.ui.components.CuttingMatBackground
import com.memorymat.app.ui.components.CuttingMatBounds
import com.memorymat.app.ui.components.CuttingMatStyle
import com.memorymat.app.ui.components.DappledSunlightOverlay
import com.memorymat.app.ui.components.MatColorFanSwitcher
import com.memorymat.app.ui.theme.MatColorScheme
import com.memorymat.app.ui.theme.MemoryMatTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max

private const val PREFS_NAME = "memory_mat_prefs"
private const val KEY_MAT_SCHEME = "mat_color_scheme"
private const val INK_WAVE_DURATION_MS = 2100
private val InkWaveEasing = CubicBezierEasing(0.32f, 0.10f, 0.25f, 1.0f)

/**
 * Full-screen AGSL RenderEffect (API 33+) that bends the cutting mat space — grid lines,
 * plus marks, ruler ticks, and grain — like a traveling liquid wave carrying the incoming
 * color outward from the bottom-left fan corner.
 */
private const val SPACE_WAVE_RIPPLE_AGSL = """
    uniform shader content;
    uniform float2 resolution;
    uniform float2 rippleOrigin;
    uniform float maxRadius;
    uniform float rippleProgress;
    uniform float3 waveTint;
    uniform float waveAmplitudePx;

    half4 main(float2 fragCoord) {
        float2 delta = fragCoord - rippleOrigin;
        float distPx = length(delta);
        float2 dir = distPx > 0.001 ? (delta / distPx) : float2(0.707, -0.707);
        float distNorm = distPx / max(maxRadius, 1.0);

        // Synced directly with CuttingMatBackground's ink front and CalendarStickerLayer lift wave
        float waveFront = rippleProgress * 1.60 - 0.18;
        float signedDist = distNorm - waveFront;

        // Traveling liquid wave packet: primary crest + gentle trailing secondary ripple
        float mainEnv = exp(-pow(signedDist / 0.115, 2.0));
        float trailEnv = exp(-pow((signedDist + 0.12) / 0.090, 2.0)) * 0.36;

        // Smooth fade in from fan and fade out cleanly past opposite corner
        float lifeFade = sin(clamp(rippleProgress, 0.0, 1.0) * 3.14159);
        float waveShape = sin(signedDist * 28.0) * mainEnv
                        + sin((signedDist + 0.12) * 34.0) * trailEnv;

        float dispPx = waveShape * waveAmplitudePx * lifeFade;
        float2 maxCoord = max(resolution - float2(1.0), float2(1.0));
        float2 warpedCoord = clamp(fragCoord - dir * dispPx, float2(0.0), maxCoord);

        // Subtle glass-like chromatic dispersion strictly along the wave crest
        float crest = mainEnv * lifeFade;
        float chromaPx = crest * 2.0;
        float2 rCoord = clamp(warpedCoord + dir * chromaPx, float2(0.0), maxCoord);
        float2 bCoord = clamp(warpedCoord - dir * chromaPx, float2(0.0), maxCoord);

        half4 baseSample = content.eval(warpedCoord);
        half r = content.eval(rCoord).r;
        half b = content.eval(bCoord).b;

        float3 col = float3(r, baseSample.g, b);

        // Soft luminous wave-crest sheen tinted subtly by the incoming mat color
        float specular = max(0.0, waveShape) * lifeFade;
        col += mix(float3(1.0), waveTint, 0.55) * (specular * 0.14);

        return half4(clamp(col, 0.0, 1.0), baseSample.a);
    }
"""

@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motionScheme = MaterialTheme.motionScheme

    val prefs = remember(context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    var activeScheme by remember {
        mutableStateOf(MatColorScheme.fromId(prefs.getString(KEY_MAT_SCHEME, null)))
    }
    var previousScheme by remember { mutableStateOf(activeScheme) }
    var rippleOrigin by remember { mutableStateOf(Offset.Zero) }
    var matBounds by remember { mutableStateOf<CuttingMatBounds?>(null) }
    var isColorMenuExpanded by remember { mutableStateOf(false) }

    val rippleProgress = remember { Animatable(1f) }
    var rippleJob by remember { mutableStateOf<Job?>(null) }

    val waveShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(SPACE_WAVE_RIPPLE_AGSL)
        } else {
            null
        }
    }
    val waveAmplitudePx = with(density) { 18.dp.toPx() }

    // M3 Expressive background blur & gentle focus scrim when the quarter-circle picker is open
    val maxBlurPx = with(density) { 14.dp.toPx() }
    val backgroundBlurProgress by animateFloatAsState(
        targetValue = if (isColorMenuExpanded) 1f else 0f,
        animationSpec = if (isColorMenuExpanded) {
            motionScheme.defaultEffectsSpec()
        } else {
            motionScheme.fastEffectsSpec()
        },
        label = "backgroundBlurProgress",
    )

    val matStyle = remember(activeScheme) {
        CuttingMatStyle(
            matColor = activeScheme.matColor,
            inkColor = activeScheme.inkColor,
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Outer blur container covers mat, stickers, and sunlight when the color picker is open
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val blurRadius = maxBlurPx * backgroundBlurProgress
                    renderEffect = if (blurRadius > 0.5f) {
                        BlurEffect(
                            radiusX = blurRadius,
                            radiusY = blurRadius,
                            edgeTreatment = TileMode.Clamp,
                        )
                    } else {
                        null
                    }
                },
        ) {
            // Apply the liquid space-wave RenderEffect specifically to the cutting mat so the
            // paper stickers riding on top stay razor-sharp as they lift and settle off the mat.
            CuttingMatBackground(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val waveProg = rippleProgress.value.coerceIn(0f, 1f)
                        renderEffect = if (
                            waveProg > 0.001f && waveProg < 0.999f &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            waveShader != null
                        ) {
                            val farthestX = max(rippleOrigin.x, size.width - rippleOrigin.x)
                            val farthestY = max(rippleOrigin.y, size.height - rippleOrigin.y)
                            val maxRadius = hypot(farthestX, farthestY).coerceAtLeast(1f)
                            val tint = activeScheme.matColor

                            waveShader.setFloatUniform("resolution", size.width, size.height)
                            waveShader.setFloatUniform("rippleOrigin", rippleOrigin.x, rippleOrigin.y)
                            waveShader.setFloatUniform("maxRadius", maxRadius)
                            waveShader.setFloatUniform("rippleProgress", waveProg)
                            waveShader.setFloatUniform("waveTint", tint.red, tint.green, tint.blue)
                            waveShader.setFloatUniform("waveAmplitudePx", waveAmplitudePx)
                            AndroidRenderEffect
                                .createRuntimeShaderEffect(waveShader, "content")
                                .asComposeRenderEffect()
                        } else {
                            null
                        }
                    },
                style = matStyle,
                previousMatColor = previousScheme.matColor,
                rippleOrigin = rippleOrigin,
                rippleProgress = { rippleProgress.value },
                onBoundsMeasured = { measured ->
                    if (matBounds != measured) {
                        matBounds = measured
                    }
                },
            )

            CalendarStickerLayer(
                matBounds = matBounds,
                rippleOrigin = rippleOrigin,
                rippleProgress = { rippleProgress.value },
                modifier = Modifier.fillMaxSize(),
            )

            DappledSunlightOverlay(
                modifier = Modifier.fillMaxSize(),
                shadowColor = {
                    lerp(
                        previousScheme.shadowColor,
                        activeScheme.shadowColor,
                        rippleProgress.value.coerceIn(0f, 1f),
                    )
                },
                sunColor = {
                    lerp(
                        previousScheme.sunColor,
                        activeScheme.sunColor,
                        rippleProgress.value.coerceIn(0f, 1f),
                    )
                },
            )
        }

        if (backgroundBlurProgress > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.14f * backgroundBlurProgress)),
            )
        }

        MatColorFanSwitcher(
            matBounds = matBounds,
            currentScheme = activeScheme,
            onExpandedChanged = { expanded -> isColorMenuExpanded = expanded },
            onSchemeCommitted = { nextScheme, origin ->
                if (nextScheme == activeScheme) return@MatColorFanSwitcher
                previousScheme = activeScheme
                activeScheme = nextScheme
                rippleOrigin = origin
                prefs.edit().putString(KEY_MAT_SCHEME, nextScheme.id).apply()

                rippleJob?.cancel()
                rippleJob = scope.launch {
                    rippleProgress.snapTo(0f)
                    rippleProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = INK_WAVE_DURATION_MS,
                            easing = InkWaveEasing,
                        ),
                    )
                    previousScheme = nextScheme
                }
            },
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun HomeScreenPreview() {
    MemoryMatTheme {
        HomeScreen()
    }
}
