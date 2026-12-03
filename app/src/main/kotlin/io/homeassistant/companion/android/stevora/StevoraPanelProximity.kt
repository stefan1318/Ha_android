package io.homeassistant.companion.android.stevora

internal class StevoraPanelProximity(maximumRangeCm: Float) {
    private val range = maximumRangeCm.takeIf { it.isFinite() && it > 0 }
    private val nearLimit = range?.let { minOf(4f, it * 0.8f) }
    private val farLimit = range?.let { minOf(5f, it * 0.95f) }
    private var near = false

    enum class Transition { ENTERED, LEFT, UNCHANGED }

    fun observe(distanceCm: Float?): Transition {
        val validDistance = distanceCm?.takeIf { it.isFinite() && it >= 0 }
        val close = when {
            validDistance == null || nearLimit == null || farLimit == null -> false
            near -> validDistance < farLimit
            else -> validDistance <= nearLimit
        }
        if (close == near) return Transition.UNCHANGED
        near = close
        return if (close) Transition.ENTERED else Transition.LEFT
    }
}
