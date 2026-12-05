package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.daisukikaffuchino.han1meviewer.HanimeConstants.HANIME_URL
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimePreview
import io.github.daisukikaffuchino.han1meviewer.logic.repository.PreviewRepository
import io.github.daisukikaffuchino.han1meviewer.logic.repository.VideoRepository
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.util.TagLocalizer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * @project Hanime1
 * @author Yenaly Liew
 * @time 2022/06/23 023 16:47
 */
class PreviewViewModel : ViewModel() {

    private val previewCache = linkedMapOf<String, UiState<HanimePreview>>()
    private val enrichAttempted = mutableSetOf<String>()
    private val enriching = mutableSetOf<String>()
    private var currentPreviewDate: String? = null
    private var loadPreviewJob: Job? = null

    private val _previewFlow =
        MutableStateFlow<UiState<HanimePreview>>(UiState.Loading)
    val previewFlow = _previewFlow.asStateFlow()

    fun getHanimePreview(date: String) {
        currentPreviewDate = date
        loadPreviewJob?.cancel()
        loadPreviewJob = viewModelScope.launch {
            previewCache[date]?.let {
                _previewFlow.value = it
                return@launch
            }
            _previewFlow.value = UiState.Loading
            val preview = loadPreview(date).withLocalizedTags()
            if (currentPreviewDate != date) return@launch
            _previewFlow.value = preview
            if (preview is UiState.Success) {
                previewCache[date] = preview
            }
        }
    }

    fun getCachedPreview(date: String): UiState<HanimePreview>? = previewCache[date]

    /**
     * 新番預告頁面現在直接使用「新番預告」搜索結果首頁的列表。
     * AV 站沒有這個類型，仍保留舊的預覽頁接口。
     */
    private suspend fun loadPreview(date: String): UiState<HanimePreview> {
        return if (SettingsRepository.baseUrl == HANIME_URL[3]) {
            PreviewRepository.getHanimePreview(date).first { it !is UiState.Loading }
        } else {
            PreviewRepository.getHanimePreviewFromSearch().first { it !is UiState.Loading }
        }
    }

    /**
     * 搜索結果只有基本資料；在卡片真正展示時再從影片詳情頁補全簡介、標籤等。
     */
    fun enrichPreview(date: String, videoCode: String?) {
        if (videoCode.isNullOrBlank()) return
        val cached = previewCache[date] as? UiState.Success ?: return
        val index = cached.data.previewInfo.indexOfFirst { it.videoCode == videoCode }
        if (index < 0) return
        val oldInfo = cached.data.previewInfo[index]
        // 舊版預覽頁已經帶有完整資料，不需要再請求詳情。
        if (oldInfo.introduction != null || oldInfo.tags.isNotEmpty()) return

        val key = "$date:$videoCode"
        if (key in enrichAttempted || !enriching.add(key)) return
        enrichAttempted += key
        viewModelScope.launch {
            var enriched = false
            try {
                val videoState = VideoRepository.getHanimeVideo(videoCode)
                    .first { it !is UiState.Loading }
                if (videoState !is UiState.Success) return@launch

                val current = previewCache[date] as? UiState.Success ?: return@launch
                val currentIndex =
                    current.data.previewInfo.indexOfFirst { it.videoCode == videoCode }
                if (currentIndex < 0) return@launch

                val video = videoState.data
                val currentOldInfo = current.data.previewInfo[currentIndex]
                val newInfo = currentOldInfo.copy(
                    title = video.chineseTitle?.takeIf { it.isNotBlank() } ?: currentOldInfo.title,
                    videoTitle = video.title,
                    introduction = video.introduction,
                    brand = video.artist?.name?.takeIf { it.isNotBlank() },
                    releaseDate = video.uploadTime?.toString() ?: currentOldInfo.releaseDate,
                    tags = TagLocalizer.localizeTags(video.tags),
                )
                val newList = current.data.previewInfo.toMutableList().also {
                    it[currentIndex] = newInfo
                }
                val updated = current.data.copy(
                    headerPicUrl = if (currentIndex == 0 && video.coverUrl.isNotBlank()) {
                        video.coverUrl
                    } else {
                        current.data.headerPicUrl
                    },
                    previewInfo = newList,
                )
                val updatedState = UiState.Success(updated)
                previewCache[date] = updatedState
                enriched = true
                if (currentPreviewDate == date &&
                    _previewFlow.value is UiState.Success
                ) {
                    _previewFlow.value = updatedState
                }
            } catch (_: Exception) {
                // 詳情補全失敗時保留搜索結果的基本資料。
            } finally {
                enriching.remove(key)
                // 允許下次顯示該卡片時重試失敗的補全請求。
                if (!enriched) enrichAttempted.remove(key)
            }
        }
    }

    private fun UiState<HanimePreview>.withLocalizedTags(): UiState<HanimePreview> {
        return if (this is UiState.Success) {
            UiState.Success(data.withLocalizedTags())
        } else {
            this
        }
    }

    private fun HanimePreview.withLocalizedTags(): HanimePreview {
        return copy(previewInfo = previewInfo.map { info ->
            info.copy(tags = TagLocalizer.localizeTags(info.tags))
        })
    }
}
