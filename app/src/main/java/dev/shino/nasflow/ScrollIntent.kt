package dev.shino.nasflow

/** Negative Y moves toward later photos. Ignore small changes of direction and flings. */
internal class ScrollIntent(private val threshold: Float) {
    private var distance = 0f

    fun onDrag(deltaY: Float, atTop: Boolean, immersive: Boolean): Boolean {
        if (deltaY == 0f) return immersive
        if (atTop && deltaY > 0f) {
            distance = 0f
            return false
        }
        val towardChange = if (immersive) deltaY else -deltaY
        distance = (distance + towardChange).coerceAtLeast(0f)
        if (distance < threshold) return immersive
        distance = 0f
        return !immersive
    }
}
