package com.gregmking.earnest.core.motion

import kotlin.math.abs
import kotlin.math.sign

/**
 * Rubber-banding past a limit: the further you pull, the less it moves, approaching
 * [limit] but never reaching it. The same curve the notification shade and iOS scroll views use.
 */
fun rubberBand(distance: Float, limit: Float): Float {
    if (limit <= 0f) return 0f
    val d = abs(distance)
    return sign(distance) * limit * (1f - 1f / (d * 0.55f / limit + 1f))
}

/** Threshold crossings, so a haptic fires once per crossing and again only after backing off. */
class ThresholdLatch(private val onCross: () -> Unit) {
    private var past = false
    fun update(isPast: Boolean) {
        if (isPast && !past) onCross()
        past = isPast
    }
    fun reset() { past = false }
}
