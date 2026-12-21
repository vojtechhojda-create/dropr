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
        } else if (vibrator.hasAmplitudeControl()) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(
                    longArrayOf(0, 28, 70, 20),
                    intArrayOf(0, 190, 0, 145),
                    -1,
                )
            )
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

    /** Soft rising pulse when waking Dropr from sleep. */
    fun wakePulse(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_CLICK,
            )
        ) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.7f, 65)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.9f, 70)
                .compose()
            vibrator.vibrate(effect)
        } else if (vibrator.hasAmplitudeControl()) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(
                    longArrayOf(0, 22, 45, 28, 45, 36),
                    intArrayOf(0, 70, 0, 125, 0, 195),
                    -1,
                )
            )
        } else {
            click(enabled)
        }
    }

    /** Crisp double-tap physical "bump" like touching two devices for NFC/QR pairing. */
    fun nfcBump(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_CLICK,
                VibrationEffect.Composition.PRIMITIVE_THUD,
            )
        ) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.75f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.95f, 85)
                .compose()
            vibrator.vibrate(effect)
        } else if (vibrator.hasAmplitudeControl()) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(
                    longArrayOf(0, 32, 65, 42),
                    intArrayOf(0, 160, 0, 220),
                    -1,
                )
            )
        } else {
            click(enabled)
        }
    }

    /** Delicate micro-tick when a new nearby device appears during discovery. */
    fun deviceFound(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.55f)
                .compose()
            vibrator.vibrate(effect)
        } else {
            tick(enabled)
        }
    }

    /** Quick triple light ripple when broadcasting files to multiple devices at once. */
    fun sendAllBurst(enabled: Boolean) {
        if (!enabled || vibrator?.hasVibrator() != true) return
        if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.8f, 65)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 1.0f, 65)
                .compose()
            vibrator.vibrate(effect)
        } else if (vibrator.hasAmplitudeControl()) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(
                    longArrayOf(0, 18, 50, 22, 50, 26),
                    intArrayOf(0, 100, 0, 145, 0, 195),
                    -1,
                )
            )
        } else {
            success(enabled)
        }
    }
}
