package io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.ui.component.AutoScrollEffect
import io.github.daisukikaffuchino.han1meviewer.ui.component.PageIndicator
import io.github.daisukikaffuchino.han1meviewer.ui.preview.ComponentPreview
import io.github.daisukikaffuchino.han1meviewer.ui.preview.fakeHeroItems
import io.github.daisukikaffuchino.han1meviewer.ui.screen.RetryableImage
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.HomeHeroAspectRatio
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.HomeHeroDefaultPageSpacing
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.HomeHeroHorizontalPadding
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.HomeHeroItem
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.HomeHeroPeekSpacing
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.HomeHeroSpec
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.rememberHomeHeroSpec
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 多页轮播时的虚拟循环倍率，使首尾可无缝衔接且 Peek 模式启动即左右对称。 */
private const val HERO_LOOP_MULTIPLIER = 400

/**
 * 显示首页顶部 Hero 轮播图。
 *
 * - 轮播项由官网运营位与下方分类行视频混排而成，见 `buildHomeHeroItems`；
 * - 多于一项时启用无缝循环与自动轮播（见 [AutoScrollEffect]）；
 * - 竖屏走 [HomeHeroSpec.Default]（16:9 满宽），横屏/平板走 [HomeHeroSpec.Peek]
 *   （主卡保持 16:9 限高居中，两侧自然露出相邻轮播图，点击侧卡可平滑聚焦到中心）。
 *
 * @param items 轮播数据，为空时不渲染内容。
 * @param onItemClick 点击当前主卡时调用，参数为视频编号。
 * @param heroSpec 由外层容器宽高计算得到的 Hero 布局规格。
 * @param modifier 应用于轮播根布局的修饰符（建议仅施加垂直间距，水平留白由内部统一控制）。
 */
@Composable
fun BannerCarousel(
    items: List<HomeHeroItem>,
    onItemClick: (String?) -> Unit,
    modifier: Modifier = Modifier,
    heroSpec: HomeHeroSpec = HomeHeroSpec.Default,
) {
    if (items.isEmpty()) return

    val isLooping = items.size > 1
    val virtualPageCount = if (isLooping) items.size * HERO_LOOP_MULTIPLIER else items.size
    val initialPage = if (isLooping) items.size * (HERO_LOOP_MULTIPLIER / 2) else 0
    val scope = rememberCoroutineScope()

    key(items.size) {
        val pagerState = rememberPagerState(
            initialPage = initialPage,
            pageCount = { virtualPageCount },
        )

        AutoScrollEffect(
            pagerState = pagerState,
            pageCount = virtualPageCount,
        )

        val currentRealPage = Math.floorMod(pagerState.currentPage, items.size)
        val isPeekMode = heroSpec is HomeHeroSpec.Peek

        BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
            val bannerHeight = when (heroSpec) {
                HomeHeroSpec.Default -> {
                    ((maxWidth - HomeHeroHorizontalPadding * 2).coerceAtLeast(0.dp)) /
                        HomeHeroAspectRatio
                }

                is HomeHeroSpec.Peek -> heroSpec.bannerSize.height
            }
            val pageSize = when (heroSpec) {
                HomeHeroSpec.Default -> PageSize.Fill
                is HomeHeroSpec.Peek -> PageSize.Fixed(heroSpec.bannerSize.width)
            }
            val contentPadding = when (heroSpec) {
                HomeHeroSpec.Default -> PaddingValues(horizontal = HomeHeroHorizontalPadding)
                is HomeHeroSpec.Peek -> PaddingValues(horizontal = heroSpec.horizontalContentPadding)
            }
            val pageSpacing = if (isPeekMode) HomeHeroPeekSpacing else HomeHeroDefaultPageSpacing
            val isCompactBanner = bannerHeight < 200.dp
            val textBottomPadding = if (items.size > 1) 26.dp else 16.dp

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bannerHeight),
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = contentPadding,
                    pageSize = pageSize,
                    pageSpacing = pageSpacing,
                    beyondViewportPageCount = 1,
                ) { page ->
                    val item = items[Math.floorMod(page, items.size)]
                    val pageTransformModifier = if (isPeekMode) {
                        Modifier.graphicsLayer {
                            val distance = abs(pagerState.getOffsetDistanceInPages(page))
                                .coerceIn(0f, 1f)
                            val scale = lerp(0.94f, 1f, 1f - distance)
                            scaleX = scale
                            scaleY = scale
                            alpha = lerp(0.72f, 1f, 1f - distance)
                        }
                    } else {
                        Modifier
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(pageTransformModifier)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                if (isPeekMode && page != pagerState.currentPage) {
                                    scope.launch { pagerState.animateScrollToPage(page) }
                                } else {
                                    onItemClick(item.videoCode)
                                }
                            },
                    ) {
                        RetryableImage(
                            model = item.imageUrl,
                            contentDescription = item.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            placeholder = painterResource(R.drawable.h_chan_loading),
                            error = painterResource(R.drawable.h_chan_load_failed),
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .fillMaxHeight(0.62f)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.72f),
                                        ),
                                    ),
                                ),
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 12.dp,
                                    bottom = textBottomPadding,
                                ),
                        ) {
                            Text(
                                text = item.title,
                                style = if (isCompactBanner) {
                                    MaterialTheme.typography.titleMedium
                                } else {
                                    MaterialTheme.typography.titleLarge
                                },
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = if (isCompactBanner) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.subtitle?.takeIf { it.isNotBlank() }?.let { desc ->
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.85f),
                                    maxLines = if (isCompactBanner) 1 else 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                PageIndicator(
                    pageCount = items.size,
                    currentPage = currentRealPage,
                    selectedColor = Color.White,
                    unselectedColor = Color.White.copy(alpha = 0.5f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
                )
            }
        }
    }
}

@Preview(showBackground = true, name = "Banner 轮播（竖屏）", widthDp = 390)
@Composable
private fun BannerCarouselPreview() {
    ComponentPreview {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .padding(vertical = 12.dp),
        ) {
            BannerCarousel(
                items = fakeHeroItems,
                onItemClick = {},
            )
        }
    }
}

@Preview(showBackground = true, name = "Banner 轮播（宽屏 Peek）", widthDp = 1000, heightDp = 700)
@Composable
private fun BannerCarouselPeekPreview() {
    ComponentPreview {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(vertical = 12.dp),
        ) {
            val heroSpec = rememberHomeHeroSpec(
                containerWidth = maxWidth,
                containerHeight = maxHeight,
            )
            BannerCarousel(
                items = fakeHeroItems,
                heroSpec = heroSpec,
                onItemClick = {},
            )
        }
    }
}
