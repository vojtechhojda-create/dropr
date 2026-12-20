package com.example.core.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Tactile feedback controller following Dropr haptic patterns:
 * - Device selection: TICK
 * - Confirmation: CLICK
 * - Success: CLICK, then TICK after 100 ms
 * - Error: two short pulses separated by 50 ms
 * - Incoming request: gentle pulse on sheet open
 * Checks primitive support and hasAmplitudeControl(), respects user toggle and system settings.
 */
class HapticsController(context: Context) {
    private val vibrator: Vibrator? = runCatching {
        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vm?.defaultVibrator
    }.getOrNull()

    fun tick(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        }
    }

    fun click(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        }
    }

    fun success(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_CLICK,
                VibrationEffect.Composition.PRIMITIVE_TICK,
            )
        ) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.8f, 100)
                .compose()
            vibrator.vibrate(effect)
        } else {
            click(enabled)
        }
    }

    fun error(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        val timings = longArrayOf(0, 35, 50, 35)
        if (vibrator.hasAmplitudeControl()) {
            val amps = intArrayOf(0, 180, 0, 180)
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
        } else {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
        }
    }

    fun incoming(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (vibrator.hasAmplitudeControl()) {
            vibrator.vibrate(VibrationEffect.createOneShot(45L, 90))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        }
    }
}
