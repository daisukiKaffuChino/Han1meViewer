package io.github.daisukikaffuchino.han1meviewer.ui.component

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** 图片轮播的默认翻页间隔。 */
val AutoScrollInterval: Duration = 5.seconds

/**
 * 让 pager 在无用户交互时自动翻页。
 *
 * 自动翻页期间不把 `pagerState.currentPage` 放入组合期 key：
 * `animateScrollToPage` 会在动画起步时就更新 `currentPage`，若作为 key 会取消自身动画
 * 并停在两页之间。因此页码仅在协程内读取，用于在手动滑动或外部切页后重新计时；
 * 手指拖动期间取消计时，退后台暂停，单页或预览下不滚动。
 *
 * @param pagerState 目标 pager 状态。
 * @param pageCount 总页数，与 [pagerState] 保持一致。
 * @param interval 两次自动翻页之间的间隔。
 */
@Composable
fun AutoScrollEffect(
    pagerState: PagerState,
    pageCount: Int,
    interval: Duration = AutoScrollInterval,
) {
    if (LocalInspectionMode.current || pageCount <= 1) return

    val lifecycleOwner = LocalLifecycleOwner.current
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()

    LaunchedEffect(pagerState, pageCount, isDragged, interval) {
        if (isDragged) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var settledPage = pagerState.currentPage
            while (true) {
                delay(interval)
                if (pagerState.isScrollInProgress) continue
                if (pagerState.currentPage != settledPage) {
                    settledPage = pagerState.currentPage
                    continue
                }
                pagerState.animateScrollToPage((settledPage + 1) % pageCount)
                settledPage = pagerState.currentPage
            }
        }
    }
}
