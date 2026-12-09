package ru.dm1sh.rechka.util

/** The display and horizontal system-bar insets used by the overlay window. */
internal data class BubbleScreen(
    val widthPx: Int,
    val density: Float,
    val leftInsetPx: Int = 0,
    val rightInsetPx: Int = 0,
) {
    fun insetAtEdge(fromLeft: Boolean): Int =
        (if (fromLeft) leftInsetPx else rightInsetPx).coerceAtLeast(0)
}

/** Geometry shared by BubbleView, the overlay and the Settings preview. */
internal object BubblePlacement {
    const val MIN_MARGIN_DP = -12
    const val MARGIN_STEP_DP = 4
    private const val DISC_SIZE_DP = 56

    fun discSizePx(density: Float, scale: Float): Int = (DISC_SIZE_DP * density * scale).toInt()

    /** BubbleView reserves extra space around the disc for its pulse/halo. */
    fun viewSizePx(discSizePx: Int): Int = discSizePx + (discSizePx * 0.6f).toInt()
    fun viewSizePx(density: Float, scale: Float): Int = viewSizePx(discSizePx(density, scale))

    /** Distance from the overlay's chosen (possibly inset) edge to screen centre. */
    fun centerMarginPx(screen: BubbleScreen, scale: Float, fromLeft: Boolean): Int {
        val halfTravel = (screen.widthPx - viewSizePx(screen.density, scale)).coerceAtLeast(0) / 2
        return (halfTravel - screen.insetAtEdge(fromLeft)).coerceAtLeast(0)
    }

    /** The first 4 dp stop whose pixel offset reaches the centre. */
    fun maxMarginDp(screen: BubbleScreen, scale: Float, fromLeft: Boolean): Int {
        require(screen.density > 0f && screen.density.isFinite())
        val center = centerMarginPx(screen, scale, fromLeft)
        if (center == 0) return 0
        // Use the exact same float-to-pixel conversion as the overlay. A
        // division followed by ceil can disagree at fractional densities.
        var low = 0
        var high = Int.MAX_VALUE / MARGIN_STEP_DP
        while (low < high) {
            val middle = low + (high - low) / 2
            if (marginPx(middle * MARGIN_STEP_DP, screen.density) >= center) high = middle
            else low = middle + 1
        }
        return low * MARGIN_STEP_DP
    }

    /** Preserve old saved values and the 4 dp grid without a fixed screen-size limit. */
    fun snapMarginDp(value: Int): Int {
        val min = MIN_MARGIN_DP.toLong()
        val step = MARGIN_STEP_DP.toLong()
        val max = min + ((Int.MAX_VALUE.toLong() - min) / step) * step
        val clamped = value.toLong().coerceIn(min, max)
        val snapped = min + ((clamped - min + step / 2) / step) * step
        return snapped.coerceAtMost(max).toInt()
    }

    fun marginPx(marginDp: Int, density: Float): Int = (snapMarginDp(marginDp) * density).toInt()

    /** Clamp a saved absolute offset to centre without overwriting it on a smaller screen. */
    fun isAtCenter(
        screen: BubbleScreen,
        scale: Float,
        fromLeft: Boolean,
        marginDp: Int,
        centerSelected: Boolean,
    ): Boolean = centerSelected ||
        marginPx(marginDp, screen.density) >= centerMarginPx(screen, scale, fromLeft)

    /** A narrower preview uses the same relative position as the real overlay. */
    fun previewTranslationPx(
        screen: BubbleScreen,
        scale: Float,
        fromLeft: Boolean,
        marginDp: Int,
        centerSelected: Boolean,
        previewWidthPx: Int,
        previewViewWidthPx: Int,
    ): Float {
        val previewHalfTravel = (previewWidthPx - previewViewWidthPx) / 2f
        val screenHalfTravel = (screen.widthPx - viewSizePx(screen.density, scale)).coerceAtLeast(0) / 2f
        val offset = when {
            isAtCenter(screen, scale, fromLeft, marginDp, centerSelected) -> previewHalfTravel
            screenHalfTravel > 0f -> {
                val physicalMargin = screen.insetAtEdge(fromLeft) + marginPx(marginDp, screen.density)
                physicalMargin / screenHalfTravel * previewHalfTravel
            }
            else -> 0f
        }
        return if (fromLeft) offset else -offset
    }
}
