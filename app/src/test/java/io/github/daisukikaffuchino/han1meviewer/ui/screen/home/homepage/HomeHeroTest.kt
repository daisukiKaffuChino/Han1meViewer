package io.github.daisukikaffuchino.han1meviewer.ui.screen.home.homepage

import androidx.compose.ui.unit.dp
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.HomePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHeroTest {

    @Test
    fun buildHomeHeroItems_placesOfficialBannerFirstAndPrioritizesWatchingNow() {
        val official = HomePage.Banner(
            title = "Official Banner",
            description = "Official Description",
            picUrl = "https://example.com/banner.jpg",
            videoCode = "100",
        )
        val latest = listOf(
            fakeVideo("101", "Latest 1"),
            fakeVideo("102", "Latest 2"),
            fakeVideo("103", "Latest 3"),
            fakeVideo("104", "Latest 4"),
            fakeVideo("105", "Latest 5"),
        )
        val watching = listOf(
            fakeVideo("201", "Watching 1", artist = "Studio A", views = "1.2万次", uploadTime = "2天前"),
            fakeVideo("100", "Dup With Official"),
            fakeVideo("202", "Watching 2", artist = "", views = "500次", uploadTime = ""),
            fakeVideo("201", "Dup Inside Watching"),
        )
        val categories = listOf(
            HomeCategory(
                key = HOME_CATEGORY_LATEST_HANIME,
                titleRes = R.string.latest_hanime,
                videos = latest,
            ),
            HomeCategory(
                key = HOME_CATEGORY_WATCHING_NOW,
                titleRes = R.string.they_watched,
                videos = watching,
            ),
        )

        val result = buildHomeHeroItems(
            homePage = emptyHomePage(banner = official),
            categories = categories,
            localizeViews = { "V:$it" },
            localizeRelativeTime = { "T:$it" },
        )

        assertEquals(1 + HERO_VIDEO_ITEM_COUNT, result.size)
        assertEquals(
            listOf("100", "201", "202", "101", "102", "103", "104"),
            result.map { it.videoCode },
        )
        assertEquals("Official Banner", result[0].title)
        assertEquals("Official Description", result[0].subtitle)
        assertEquals("Studio A · V:1.2万次 · T:2天前", result[1].subtitle)
        assertEquals("V:500次", result[2].subtitle)
    }

    @Test
    fun buildHomeHeroItems_handlesMissingOfficialBannerAndBlankDescription() {
        val categories = listOf(
            HomeCategory(
                key = HOME_CATEGORY_LATEST_RELEASE,
                titleRes = R.string.latest_release,
                videos = listOf(fakeVideo("301", "Release 1", artist = null, views = null, uploadTime = null)),
            ),
        )

        val noBannerResult = buildHomeHeroItems(
            homePage = emptyHomePage(banner = null),
            categories = categories,
            localizeViews = { it },
            localizeRelativeTime = { it },
        )
        assertEquals(1, noBannerResult.size)
        assertEquals("301", noBannerResult[0].videoCode)
        assertNull(noBannerResult[0].subtitle)

        val blankDescResult = buildHomeHeroItems(
            homePage = emptyHomePage(
                banner = HomePage.Banner(
                    title = "Official",
                    description = "   ",
                    picUrl = "https://example.com/b.jpg",
                    videoCode = "999",
                ),
            ),
            categories = emptyList(),
            localizeViews = { it },
            localizeRelativeTime = { it },
        )
        assertEquals(1, blankDescResult.size)
        assertNull(blankDescResult[0].subtitle)
    }

    @Test
    fun buildHomeHeroItems_respectsFilteredCategoriesAndDedupesAcrossRows() {
        val homePage = emptyHomePage(
            banner = null,
            watchingNow = mutableListOf(fakeVideo("500", "Hidden Watching")),
            ecchiAnime = mutableListOf(fakeVideo("600", "Shared Video"), fakeVideo("601", "Ecchi 2")),
            latestRelease = mutableListOf(fakeVideo("600", "Shared Video"), fakeVideo("700", "Release 1")),
        )
        val visibleCategories = buildCategoryList(
            homePage = homePage,
            isAVSite = false,
            categoryOrder = listOf(HOME_CATEGORY_LATEST_RELEASE, HOME_CATEGORY_LATEST_HANIME),
            hiddenKeys = setOf(HOME_CATEGORY_WATCHING_NOW),
        )

        val result = buildHomeHeroItems(
            homePage = homePage,
            categories = visibleCategories,
            localizeViews = { it },
            localizeRelativeTime = { it },
        )

        // Hidden watchingNow must never appear; order follows visibleCategories with deduplication.
        assertEquals(listOf("600", "700", "601"), result.map { it.videoCode })
    }

    @Test
    fun calculateHomeHeroSpec_usesDefaultOnPortraitPhoneAndPortraitTablet() {
        assertEquals(
            HomeHeroSpec.Default,
            calculateHomeHeroSpec(containerWidth = 390.dp, containerHeight = 844.dp),
        )
        assertEquals(
            HomeHeroSpec.Default,
            calculateHomeHeroSpec(containerWidth = 800.dp, containerHeight = 1280.dp),
        )
    }

    @Test
    fun calculateHomeHeroSpec_usesPeekOnLandscapePhoneBehindPermanentDrawer() {
        // 800dp landscape phone minus 280dp permanent sidebar leaves 520dp < 600dp.
        val narrowLandscape = calculateHomeHeroSpec(
            containerWidth = 520.dp,
            containerHeight = 360.dp,
        )
        assertTrue(narrowLandscape is HomeHeroSpec.Peek)
        narrowLandscape as HomeHeroSpec.Peek
        assertEquals(151.2f, narrowLandscape.bannerSize.height.value, 0.2f)
        assertEquals(
            narrowLandscape.bannerSize.height.value * HomeHeroAspectRatio,
            narrowLandscape.bannerSize.width.value,
            0.2f,
        )
        assertTrue(narrowLandscape.horizontalContentPadding >= 48.dp)
    }

    @Test
    fun calculateHomeHeroSpec_usesPeekOnLandscapeTablet() {
        // 1280dp landscape tablet minus 280dp permanent sidebar leaves 1000dp.
        val tabletLandscape = calculateHomeHeroSpec(
            containerWidth = 1000.dp,
            containerHeight = 800.dp,
        )
        assertTrue(tabletLandscape is HomeHeroSpec.Peek)
        tabletLandscape as HomeHeroSpec.Peek
        assertEquals(336f, tabletLandscape.bannerSize.height.value, 0.2f)
        assertEquals(597.33f, tabletLandscape.bannerSize.width.value, 0.5f)
        assertEquals(201.33f, tabletLandscape.horizontalContentPadding.value, 0.5f)
    }

    @Test
    fun calculateHomeHeroSpec_avoidsThinSliverOnSquareFoldable() {
        // Unfolded square-ish window where height barely exceeds 42% would produce a tiny sliver.
        val foldable = calculateHomeHeroSpec(
            containerWidth = 673.dp,
            containerHeight = 841.dp,
        )
        assertEquals(HomeHeroSpec.Default, foldable)
    }

    @Test
    fun calculateHomeHeroSpec_enforcesMinHeightOnShortSplitScreenWindow() {
        val shortSplit = calculateHomeHeroSpec(
            containerWidth = 600.dp,
            containerHeight = 260.dp,
        )
        assertTrue(shortSplit is HomeHeroSpec.Peek)
        shortSplit as HomeHeroSpec.Peek
        assertEquals(140f, shortSplit.bannerSize.height.value, 0.1f)
    }

    private fun fakeVideo(
        videoCode: String,
        title: String,
        artist: String? = "Artist $videoCode",
        views: String? = "100次",
        uploadTime: String? = "1天前",
    ) = HanimeInfo(
        title = title,
        coverUrl = "https://example.com/$videoCode.jpg",
        videoCode = videoCode,
        duration = "10:00",
        currentArtist = artist,
        views = views,
        uploadTime = uploadTime,
        genre = null,
        itemType = HanimeInfo.NORMAL,
    )

    private fun emptyHomePage(
        banner: HomePage.Banner?,
        ecchiAnime: MutableList<HanimeInfo> = mutableListOf(),
        latestRelease: MutableList<HanimeInfo> = mutableListOf(),
        watchingNow: MutableList<HanimeInfo> = mutableListOf(),
    ) = HomePage(
        csrfToken = null,
        avatarUrl = null,
        username = null,
        banner = banner,
        latestHanime = mutableListOf(),
        latestRelease = latestRelease,
        ecchiAnime = ecchiAnime,
        shortEpisodeAnime = mutableListOf(),
        twoPointFiveDAnime = mutableListOf(),
        threeDCG = mutableListOf(),
        motionAnime = mutableListOf(),
        twoDAnime = mutableListOf(),
        aiGenerated = mutableListOf(),
        mmd = mutableListOf(),
        cosplay = mutableListOf(),
        watchingNow = watchingNow,
        newAnimeTrailer = mutableListOf(),
        userId = "",
    )
}
