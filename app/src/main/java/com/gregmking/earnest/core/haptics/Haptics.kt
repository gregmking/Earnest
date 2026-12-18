package com.gregmking.earnest.core.haptics

import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * The app's haptic vocabulary. Screens call these by meaning, never raw constants,
 * so the mapping lives in exactly one place.
 *
 * Standard interactions use Compose [HapticFeedbackType]. Three signature moments
 * ([detach], [reattach], [follow]) use Pixel-grade [VibrationEffect.Composition] primitives
 * with [VibrationAttributes.USAGE_TOUCH] (which honors Android 13+'s system "Touch feedback"
 * setting natively) and fall back cleanly to standard haptics when unsupported (never firing both).
 */
class Haptics(
    private val feedback: HapticFeedback,
    private val vibrator: Vibrator? = null,
) {
    private val detachEffect: VibrationEffect? = runCatching {
        vibrator
            ?.takeIf {
                it.hasVibrator() && it.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                    VibrationEffect.Composition.PRIMITIVE_CLICK,
                )
            }
            ?.let {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.40f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.80f, 10)
                    .compose()
            }
    }.getOrNull()

    private val reattachEffect: VibrationEffect? = runCatching {
        vibrator
            ?.takeIf {
                it.hasVibrator() && it.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                )
            }
            ?.let {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f)
                    .compose()
            }
    }.getOrNull()

    private val followEffect: VibrationEffect? = runCatching {
        vibrator
            ?.takeIf {
                it.hasVibrator() && it.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_QUICK_RISE,
                    VibrationEffect.Composition.PRIMITIVE_TICK,
                )
            }
            ?.let {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.35f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.65f, 15)
                    .compose()
            }
    }.getOrNull()

    /** A button press: play/pause, skip, Play and Shuffle. */
    fun press() = feedback.performHapticFeedback(HapticFeedbackType.VirtualKey)

    /** Scrubbing the seek bar passed another step. */
    fun scrubTick() = feedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)

    /** A drag gesture (scrubbing) was let go. */
    fun release() = feedback.performHapticFeedback(HapticFeedbackType.GestureEnd)

    /** Stepping through discrete choices: fast-scroll letters, segmented buttons. */
    fun tick() = feedback.performHapticFeedback(HapticFeedbackType.SegmentTick)

    /** A switch or toggle changed state. */
    fun toggle(on: Boolean) = feedback.performHapticFeedback(
        if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff,
    )

    /** A drag crossed the point where releasing will commit it. */
    fun threshold() = feedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)

    /** Magnetic detach: a swiped card broke free from its neighbours. */
    fun detach() {
        if (!playSignature(detachEffect)) threshold()
    }

    /** Magnetic re-attach: a detached card pulled back into its stack. */
    fun reattach() {
        if (!playSignature(reattachEffect)) tick()
    }

    /** Following a show: a short rising pop as the button fills. */
    fun follow() {
        if (!playSignature(followEffect)) toggle(true)
    }

    /** Something finished successfully (permission granted, scan complete). */
    fun confirm() = feedback.performHapticFeedback(HapticFeedbackType.Confirm)

    /** The action can't happen (no next episode). */
    fun reject() = feedback.performHapticFeedback(HapticFeedbackType.Reject)

    /** Plays [effect] if supported; returns false to trigger the standard fallback. */
    private fun playSignature(effect: VibrationEffect?): Boolean {
        val v = vibrator ?: return false
        if (effect == null) return false
        return runCatching {
            v.vibrate(effect, TOUCH_ATTRIBUTES)
            true
        }.getOrDefault(false)
    }

    private companion object {
        val TOUCH_ATTRIBUTES: VibrationAttributes = VibrationAttributes.Builder()
            .setUsage(VibrationAttributes.USAGE_TOUCH)
            .build()
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val feedback = LocalHapticFeedback.current
    val localContext = LocalContext.current
    val context = localContext.applicationContext ?: localContext
    return remember(feedback, context) {
        val vibrator = runCatching { context.getSystemService(VibratorManager::class.java)?.defaultVibrator }.getOrNull()
        Haptics(feedback = feedback, vibrator = vibrator)
    }
}
