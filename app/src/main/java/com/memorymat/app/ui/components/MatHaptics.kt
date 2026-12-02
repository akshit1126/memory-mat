package com.memorymat.app.ui.components

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Tactile haptic engine tailored for Memory Mat.
 * Uses hardware composition primitives when supported by the device HAL, and falls back to
 * crisp short amplitude-sculpted micro-pulses on devices (like Nothing Phone 4a Pro) whose HAL
 * exposes amplitude control without predefined primitives/effects.
 */
class MatHaptics(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val hasVibrator: Boolean = vibrator?.hasVibrator() == true
    private val hasAmplitude: Boolean = vibrator?.hasAmplitudeControl() == true

    private val supportsPrimitives: Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && vibrator != null) {
        val results = vibrator.arePrimitivesSupported(
            VibrationEffect.Composition.PRIMITIVE_CLICK,
            VibrationEffect.Composition.PRIMITIVE_TICK,
        )
        results.size == 2 && results[0] && results[1]
    } else {
        false
    }

    fun pressDown() {
        if (supportsPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            playPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.45f)
        } else {
            playOneShot(durationMs = 12L, amplitude = 115)
        }
    }

    fun longPressBloom() {
        if (supportsPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            playPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.85f)
        } else {
            playOneShot(durationMs = 26L, amplitude = 205)
        }
    }

    fun swatchTick() {
        if (supportsPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            playPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.75f)
        } else {
            playOneShot(durationMs = 14L, amplitude = 170)
        }
    }

    fun cancelTick() {
        if (supportsPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            playPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.35f)
        } else {
            playOneShot(durationMs = 10L, amplitude = 95)
        }
    }

    fun confirmSelect() {
        if (!hasVibrator) return
        if (supportsPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.7f, 0)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1.0f, 38)
                .compose()
            vibrator?.vibrate(effect)
        } else {
            val timings = longArrayOf(0L, 16L, 34L, 22L)
            val amplitudes = if (hasAmplitude) {
                intArrayOf(0, 165, 0, 225)
            } else {
                intArrayOf(0, VibrationEffect.DEFAULT_AMPLITUDE, 0, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator?.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
        }
    }

    fun inkRippleLaunch() {
        if (supportsPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            playPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.65f)
        } else {
            playOneShot(durationMs = 18L, amplitude = 145)
        }
    }

    fun dismiss() {
        if (supportsPrimitives && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            playPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.30f)
        } else {
            playOneShot(durationMs = 10L, amplitude = 85)
        }
    }

    private fun playPrimitive(primitiveId: Int, scale: Float) {
        if (!hasVibrator || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val effect = VibrationEffect.startComposition()
            .addPrimitive(primitiveId, scale)
            .compose()
        vibrator?.vibrate(effect)
    }

    private fun playOneShot(durationMs: Long, amplitude: Int) {
        if (!hasVibrator) return
        val amp = if (hasAmplitude) amplitude.coerceIn(1, 255) else VibrationEffect.DEFAULT_AMPLITUDE
        vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, amp))
    }
}

@Composable
fun rememberMatHaptics(): MatHaptics {
    val context = LocalContext.current
    return remember(context) { MatHaptics(context.applicationContext) }
}
