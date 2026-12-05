package io.github.daisukikaffuchino.han1meviewer.logic.repository

import io.github.daisukikaffuchino.han1meviewer.NEW_ANIME_PREVIEW_GENRE
import io.github.daisukikaffuchino.han1meviewer.logic.Parser
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimePreview
import io.github.daisukikaffuchino.han1meviewer.logic.network.HanimeApi
import io.github.daisukikaffuchino.han1meviewer.logic.network.NetworkErrorMapper.handleException
import io.github.daisukikaffuchino.han1meviewer.logic.network.NetworkErrorMapper.throwRequestException
import io.github.daisukikaffuchino.han1meviewer.logic.network.websiteIOFlow
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.replaceBackupMediaCdnHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * 预告 / 预览页。
 */
object PreviewRepository {

    fun getHanimePreview(date: String) = websiteIOFlow(
        request = { HanimeApi.getHanimePreview(date) },
        action = Parser::hanimePreview
    )

    /**
     * 從「新番預告」搜索結果加載預覽數據。
     *
     * 網站已把新番預告遷移到 `search?page=1&genre=新番預告`，
     * 這裡直接使用搜索結果首頁的影片列表，並轉換成原有的 [HanimePreview] 模型。
     */
    fun getHanimePreviewFromSearch() = flow<UiState<HanimePreview>> {
        val requestResult = HanimeApi.getHanimeSearchResult(
            page = 1,
            query = null,
            genre = NEW_ANIME_PREVIEW_GENRE,
            sort = null,
            broad = false,
            date = null,
            duration = null,
            tags = emptySet(),
            brands = emptySet(),
        )
        val resultBody = requestResult.body()?.string()?.replaceBackupMediaCdnHost()
        if (!requestResult.isSuccessful || resultBody == null) {
            requestResult.throwRequestException()
        }
        val list = when (val state = Parser.hanimeSearch(resultBody)) {
            is PagedUiState.Success -> state.data.list
            PagedUiState.NoMoreData, PagedUiState.Empty, PagedUiState.Loading -> emptyList()
            is PagedUiState.Error -> throw state.throwable
        }
        emit(UiState.Success(Parser.hanimePreviewFromSearch(list)))
    }.catch { e ->
        emit(UiState.Error(handleException(e)))
    }.flowOn(Dispatchers.IO)
}
