package ru.dm1sh.rechka.util

import android.content.Context
import android.view.WindowInsets
import android.view.WindowManager

/** Read the bounds from the same context/WindowManager that owns the overlay. */
internal fun bubbleScreenMetrics(context: Context): BubbleScreen {
    val displayMetrics = context.resources.displayMetrics
    val windowMetrics = runCatching {
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).currentWindowMetrics
    }.getOrNull()
    val insets = runCatching {
        windowMetrics?.windowInsets?.getInsets(WindowInsets.Type.systemBars())
    }.getOrNull()
    val width = windowMetrics?.bounds?.width()?.takeIf { it > 0 }
        ?: displayMetrics.widthPixels.coerceAtLeast(1)
    val density = displayMetrics.density.takeIf { it > 0f && it.isFinite() } ?: 1f
    return BubbleScreen(width, density, insets?.left ?: 0, insets?.right ?: 0)
}
