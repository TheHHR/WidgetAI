package com.widgetai.app.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.abs

/** Android's window recomposer tracks the system animator duration scale. */
@Composable
internal fun rememberReduceMotion(): Boolean =
    rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f

@Composable
internal fun StudioPager(state: PagerState, content: @Composable (Int) -> Unit) {
    val reduceMotion = rememberReduceMotion()
    HorizontalPager(state = state, modifier = Modifier.fillMaxSize()) { page ->
        // Native pager owns positioning (including RTL); only decorate the drawing layer.
        val transition = if (reduceMotion) Modifier else Modifier.graphicsLayer {
            val distance = abs((state.currentPage - page) + state.currentPageOffsetFraction).coerceAtMost(1f)
            scaleX = 1f - 0.025f * distance
            scaleY = scaleX
            alpha = 1f - 0.12f * distance
        }
        Box(Modifier.fillMaxSize().then(transition)) { content(page) }
    }
}

internal suspend fun PagerState.switchTab(index: Int, reduceMotion: Boolean) {
    if (index !in 0 until pageCount) return
    if (reduceMotion) scrollToPage(index) else animateScrollToPage(index, animationSpec = tween(280))
}
