package io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.daisukikaffuchino.han1meviewer.logic.AppUpdateInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.Announcement
import io.github.daisukikaffuchino.han1meviewer.ui.preview.ComponentPreview
import io.github.daisukikaffuchino.han1meviewer.ui.preview.fakeAnnouncements
import io.github.daisukikaffuchino.han1meviewer.ui.preview.fakeHomePage
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.component.AnnouncementCard
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.component.AppUpdateCard
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.component.BannerCarousel
import io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage.component.CategoryRow

/**
 * 渲染首页可滚动内容区域。
 *
 * 顶部 Hero 轮播由官网运营位与下方分类行视频混排而成，见 [buildHomeHeroItems]；
 * 宽屏/横屏下由 [rememberHomeHeroSpec] 切换为限高 16:9 居中 Peek 轮播。
 *
 * @param data 主页数据
 * @param onEvent 主页事件回调
 * @param onCloseAnnouncement 关闭公告时调用。
 * @param modifier 应用于列表根布局的修饰符。
 */
@Composable
fun HomePageContent(
    data: HomeData,
    updateInfo: AppUpdateInfo?,
    updateAnnouncement: Announcement?,
    isAVSite: Boolean,
    onEvent: (HomeUiEvent) -> Unit,
    onCloseAnnouncement: () -> Unit,
    contentTopPadding: Dp,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    categoryOrder: List<String> = homeCategoryOrder,
    hiddenCategoryKeys: Set<String> = hiddenHomeCategoryKeys,
) {
    val announcements = remember(data.announcements) {
        data.announcements.filter { it.isActive }
    }
    val categories = remember(data.page, isAVSite, categoryOrder, hiddenCategoryKeys) {
        buildCategoryList(
            homePage = data.page,
            isAVSite = isAVSite,
            categoryOrder = categoryOrder,
            hiddenKeys = hiddenCategoryKeys,
        )
    }
    val heroItems = remember(data.page, categories) {
        buildHomeHeroItems(data.page, categories)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val heroSpec = rememberHomeHeroSpec(
            containerWidth = maxWidth,
            containerHeight = maxHeight,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = contentTopPadding),
        ) {
            if (heroItems.isNotEmpty()) {
                item(key = "banner") {
                    BannerCarousel(
                        items = heroItems,
                        heroSpec = heroSpec,
                        onItemClick = { videoCode ->
                            videoCode?.let {
                                onEvent(HomeUiEvent.OpenVideo(it))
                            }
                        },
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
            }
            if (updateInfo != null) {
                item(key = "app_update_${updateInfo.versionCode}") {
                    AppUpdateCard(
                        updateInfo = updateInfo,
                        onUpdateClick = {
                            onEvent(HomeUiEvent.OpenUpdatePage(updateInfo.downloadUrl))
                        },
                        onIgnoreClick = {
                            onEvent(HomeUiEvent.IgnoreUpdate(updateInfo.versionCode))
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            if (updateAnnouncement != null) {
                item(key = "update_announcement") {
                    AnnouncementCard(
                        announcements = listOf(updateAnnouncement),
                        onAnnouncementClick = { announcement ->
                            onEvent(HomeUiEvent.ShowAnnouncementDialog(announcement))
                        },
                        onClose = null,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
            if (announcements.isNotEmpty()) {
                item(key = "announcement") {
                    AnnouncementCard(
                        announcements = announcements,
                        onAnnouncementClick = { announcement ->
                            onEvent(HomeUiEvent.ShowAnnouncementDialog(announcement))
                        },
                        onClose = onCloseAnnouncement,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
            categories.forEach { category ->
                item(key = "category_${category.titleRes}") {
                    CategoryRow(
                        title = stringResource(category.titleRes),
                        videos = category.videos,
                        onMoreClick = {
                            val params = category.toAdvancedSearchParams()
                            if (params.isNotEmpty()) {
                                onEvent(HomeUiEvent.NavigateToSearchAdvanced(params))
                            }
                        },
                        onVideoClick = { code ->
                            onEvent(HomeUiEvent.OpenVideo(code))
                        },
                        onVideoLongClick = { _, _ ->
                            // onEvent(HomeUiEvent.LongPressVideoCopy(code, title))
                        },
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "首页主内容")
@Composable
private fun HomePageContentPreview() {
    ComponentPreview {
        Surface(color = MaterialTheme.colorScheme.background) {
            HomePageContent(
                data = HomeData(
                    page = fakeHomePage,
                    announcements = fakeAnnouncements,
                ),
                updateInfo = AppUpdateInfo(
                    versionName = "26.1.0",
                    versionCode = 260720,
                    downloadUrl = "https://example.com",
                    updateDescription = "A new version is ready.",
                    forceUpdate = false,
                ),
                updateAnnouncement = fakeAnnouncements.first(),
                isAVSite = false,
                onEvent = {},
                onCloseAnnouncement = {},
                contentTopPadding = 72.dp,
            )
        }
    }
}

@Preview(showBackground = true, name = "首页主内容（宽屏 Peek）", widthDp = 1000, heightDp = 700)
@Composable
private fun HomePageContentWidePreview() {
    ComponentPreview {
        Surface(color = MaterialTheme.colorScheme.background) {
            HomePageContent(
                data = HomeData(
                    page = fakeHomePage,
                    announcements = emptyList(),
                ),
                updateInfo = null,
                updateAnnouncement = null,
                isAVSite = false,
                onEvent = {},
                onCloseAnnouncement = {},
                contentTopPadding = 72.dp,
            )
        }
    }
}
