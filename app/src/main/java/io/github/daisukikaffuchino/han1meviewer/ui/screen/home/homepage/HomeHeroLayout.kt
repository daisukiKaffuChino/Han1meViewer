package io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/** 首页 Hero 轮播的标准宽高比。 */
const val HomeHeroAspectRatio = 16f / 9f

/** 首页 Hero 默认模式下的水平留白（与下方卡片保持对齐）。 */
val HomeHeroHorizontalPadding = 12.dp

/** Peek 模式下相邻轮播卡片之间的间距。 */
val HomeHeroPeekSpacing = 12.dp

/** 默认模式下相邻页的间距（略大于水平留白，避免静止时在边缘露出邻页像素）。 */
val HomeHeroDefaultPageSpacing = 16.dp

/** 宽屏/横屏下 Banner 高度占容器高度的最大比例。 */
private const val HeroMaxHeightWindowRatio = 0.42f

/** 限高模式下的最小高度下限，避免超矮分屏窗口中卡片过小难以辨认文字。 */
private val HeroMinConstrainedHeight = 140.dp

/** 进入 Peek 模式所需的最小单侧留白（留白减去卡片间距后，两侧至少各露出 36dp 邻卡）。 */
private val HeroMinPeekContentPadding = 48.dp

/**
 * 首页顶部 Hero 轮播的布局规格。
 */
sealed interface HomeHeroSpec {
    /**
     * 默认模式：单卡占满可用宽度（扣除两侧 [HomeHeroHorizontalPadding]），按 16:9 计算高度。
     */
    data object Default : HomeHeroSpec

    /**
     * 限高 Peek 模式：主卡保持 16:9 且高度受容器高度约束并居中，两侧露出相邻轮播图。
     *
     * @param bannerSize 主卡的 16:9 渲染尺寸。
     * @param horizontalContentPadding 传入 `HorizontalPager` 的单侧 `contentPadding`，使主卡居中。
     */
    data class Peek(
        val bannerSize: DpSize,
        val horizontalContentPadding: Dp,
    ) : HomeHeroSpec
}

/**
 * 根据首页内容区可用宽高计算 Hero 轮播规格。
 *
 * 与固定 `width >= 600dp` 断点不同，本项目横屏存在 280dp 常驻侧边栏，手机横屏下剩余内容宽
 * 可能在 520~600dp 之间；直接以「16:9 自然高度是否超过容器高度比例」决定是否限高，可以同时
 * 兼顾横屏手机与横屏平板：
 * - 竖屏手机 / 竖屏平板：`naturalHeight` 不超过容器高度的 42%，走 [HomeHeroSpec.Default]；
 * - 横屏手机 / 横屏平板：高度受限于容器高度的 42%（不低于 140dp），宽度保持 16:9 不裁图，
 *   且仅在单侧剩余空间满足 [HeroMinPeekContentPadding] 时启用 [HomeHeroSpec.Peek]，
 *   防止方形折叠屏等临界尺寸在边缘出现窄条残影。
 */
fun calculateHomeHeroSpec(
    containerWidth: Dp,
    containerHeight: Dp,
): HomeHeroSpec {
    val contentWidth = (containerWidth - HomeHeroHorizontalPadding * 2).coerceAtLeast(0.dp)
    if (contentWidth <= 0.dp || containerHeight <= 0.dp) return HomeHeroSpec.Default

    val naturalHeight = contentWidth / HomeHeroAspectRatio
    val maxAllowedHeight = maxOf(containerHeight * HeroMaxHeightWindowRatio, HeroMinConstrainedHeight)
    if (naturalHeight <= maxAllowedHeight) return HomeHeroSpec.Default

    val heroHeight = maxAllowedHeight
    val bannerWidth = heroHeight * HomeHeroAspectRatio
    val horizontalContentPadding = (containerWidth - bannerWidth) / 2f
    if (horizontalContentPadding < HeroMinPeekContentPadding) {
        return HomeHeroSpec.Default
    }

    return HomeHeroSpec.Peek(
        bannerSize = DpSize(width = bannerWidth, height = heroHeight),
        horizontalContentPadding = horizontalContentPadding,
    )
}

@Composable
fun rememberHomeHeroSpec(
    containerWidth: Dp,
    containerHeight: Dp,
): HomeHeroSpec = remember(containerWidth, containerHeight) {
    calculateHomeHeroSpec(
        containerWidth = containerWidth,
        containerHeight = containerHeight,
    )
}
