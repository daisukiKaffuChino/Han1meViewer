package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import io.github.daisukikaffuchino.utils.LogUtil
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ViewModel
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.repository.CommentRepository
import io.github.daisukikaffuchino.han1meviewer.logic.model.CommentPlace
import io.github.daisukikaffuchino.han1meviewer.logic.model.PostCommentResult
import io.github.daisukikaffuchino.han1meviewer.logic.model.ReportReason
import io.github.daisukikaffuchino.han1meviewer.logic.model.VideoCommentArgs
import io.github.daisukikaffuchino.han1meviewer.logic.model.VideoComments
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.han1meviewer.ui.screen.video.CommentSortType
import io.github.daisukikaffuchino.han1meviewer.util.toUiMessage
import io.github.daisukikaffuchino.han1meviewer.ui.viewmodel.AppViewModel.csrfToken
import io.github.daisukikaffuchino.utils.applicationContext
import io.github.daisukikaffuchino.utils.loadAssetAs
import io.github.daisukikaffuchino.utils.SonnerToast
import io.github.daisukikaffuchino.utils.unsafeLazy
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * @project Han1meViewer
 * @author Yenaly Liew
 * @time 2022/06/28 028 14:18
 */
class CommentViewModel : ViewModel() {

    data class CommentUiState(
        val firstVisibleItemIndex: Int = 0,
        val firstVisibleItemScrollOffset: Int = 0,
        val childCommentId: String? = null,
    )

    lateinit var code: String

    private val commentUiStateMap = mutableMapOf<String, CommentUiState>()

    var currentUserId: String? = null
    //reportMessage为点击举报按钮之后的响应及错误信息
    private val _reportMessage = MutableSharedFlow<Message>()
    val reportMessage = _reportMessage.asSharedFlow()
    data class Message(
        @param:StringRes val resId: Int,
        val args: List<Any> = emptyList()
    )

    private val _videoCommentStateFlow =
        MutableStateFlow<UiState<VideoComments>>(UiState.Loading)
    val videoCommentStateFlow = _videoCommentStateFlow.asStateFlow()

    private val _videoReplyStateFlow =
        MutableStateFlow<UiState<VideoComments>>(UiState.Loading)
    val videoReplyStateFlow = _videoReplyStateFlow.asStateFlow()

    private val _videoCommentFlow = MutableStateFlow(emptyList<VideoComments.VideoComment>())
    val videoCommentFlow = _videoCommentFlow.asStateFlow()

    private var commentRequestJob: Job? = null

    /**
     * 2025-11 改版：评论分批加载（每批 100 条）。
     * 首屏响应带分页信息，列表滚到底部时用 nextCommentOffset 拉取下一批。
     */
    private val _hasMoreComments = MutableStateFlow(false)
    val hasMoreCommentsFlow = _hasMoreComments.asStateFlow()

    private var nextCommentOffset: Int? = null
    private var currentCommentType: String? = null
    private var loadingMoreComments = false
    private var loadMoreToken = 0L
    private var loadMoreJob: Job? = null
    private var replyRequestJob: Job? = null

    /**
     * 最近一次請求的評論目標（影片代碼或預覽月份）。
     * 用於避免把上一個月份的預取評論誤用到新的月份。
     */
    var lastCommentCode: String? = null
        private set

    private val _videoReplyFlow = MutableStateFlow(emptyList<VideoComments.VideoComment>())
    val videoReplyFlow = _videoReplyFlow.asStateFlow()

    private val _postCommentFlow =
        MutableSharedFlow<UiState<PostCommentResult>>(replay = 0)
    val postCommentFlow = _postCommentFlow.asSharedFlow()

    private val _postReplyFlow =
        MutableSharedFlow<UiState<PostCommentResult>>(replay = 0)
    val postReplyFlow = _postReplyFlow.asSharedFlow()

    private val _commentLikeFlow =
        MutableSharedFlow<UiState<VideoCommentArgs>>(replay = 0)
    val commentLikeFlow = _commentLikeFlow.asSharedFlow()
    val reportReason by unsafeLazy {
        loadAssetAs<List<ReportReason>>("report_reason.json").orEmpty()
    }

    private val _currentSortType = MutableStateFlow(CommentSortType.LATEST)
    val currentSortType = _currentSortType.asStateFlow()
    fun setSortType(type: CommentSortType) {
        _currentSortType.value = type
    }

    fun getCommentUiState(code: String): CommentUiState {
        return commentUiStateMap[code] ?: CommentUiState()
    }

    fun setCommentScrollState(
        code: String,
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
    ) {
        val current = commentUiStateMap[code] ?: CommentUiState()
        commentUiStateMap[code] = current.copy(
            firstVisibleItemIndex = firstVisibleItemIndex,
            firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
        )
    }

    fun setChildCommentId(code: String, childCommentId: String?) {
        val current = commentUiStateMap[code] ?: CommentUiState()
        commentUiStateMap[code] = current.copy(childCommentId = childCommentId)
    }

    fun clearCommentData() {
        commentRequestJob?.cancel()
        commentRequestJob = null
        loadMoreToken++
        loadMoreJob?.cancel()
        loadMoreJob = null
        loadingMoreComments = false
        _hasMoreComments.value = false
        nextCommentOffset = null
        _videoCommentFlow.value = emptyList()
    }

    fun getComment(type: String, code: String) {
        lastCommentCode = code
        currentCommentType = type
        _hasMoreComments.value = false
        nextCommentOffset = null
        commentRequestJob?.cancel()
        loadMoreToken++
        loadMoreJob?.cancel()
        loadMoreJob = null
        loadingMoreComments = false
        commentRequestJob = viewModelScope.launch {
            _videoCommentStateFlow.value = UiState.Loading
            CommentRepository.getComments(type, code).collect { state ->
                _videoCommentStateFlow.value = state
                if (state is UiState.Success) {
                    _hasMoreComments.value = state.data.hasMoreComments
                    nextCommentOffset = state.data.nextCommentOffset
                }
                _videoCommentFlow.update { prevList ->
                    when (state) {
                        is UiState.Success -> state.data.videoComment
                        is UiState.Loading -> emptyList()
                        else -> prevList
                    }
                }
            }
        }
    }

    /**
     * 预取/进场场景的加载：同一目标已成功加载过或正在加载则跳过请求。
     */
    fun getCommentIfNeeded(type: String, code: String) {
        if (lastCommentCode == code &&
            currentCommentType == type &&
            (_videoCommentStateFlow.value is UiState.Success || commentRequestJob?.isActive == true)
        ) {
            return
        }
        getComment(type, code)
    }

    /**
     * 加载下一批评论（网站每批 100 条）。列表滚动接近底部时调用，
     * 无更多分页或正在加载时为空操作；与网站一致按 data-comment-id 去重。
     */
    fun loadMoreComments() {
        val type = currentCommentType ?: return
        val code = lastCommentCode ?: return
        if (!_hasMoreComments.value || loadingMoreComments) return
        val offset = nextCommentOffset ?: return
        val token = ++loadMoreToken
        loadingMoreComments = true
        loadMoreJob = viewModelScope.launch {
            try {
                CommentRepository.getComments(type, code, offset).collect { state ->
                    if (state is UiState.Success &&
                        loadMoreToken == token &&
                        lastCommentCode == code &&
                        currentCommentType == type
                    ) {
                        _videoCommentFlow.update { prevList ->
                            mergeDistinctByKey(
                                existing = prevList,
                                incoming = state.data.videoComment,
                                key = VideoComments.VideoComment::stableKey,
                            ).first
                        }
                        _hasMoreComments.value = state.data.hasMoreComments
                        nextCommentOffset = state.data.nextCommentOffset
                    }
                }
            } finally {
                if (loadMoreToken == token) {
                    loadingMoreComments = false
                }
            }
        }
    }

    fun updateComments(comments: List<VideoComments.VideoComment>) {
        _videoCommentFlow.update { comments }
    }

    fun getCommentReply(commentId: String) {
        replyRequestJob?.cancel()
        replyRequestJob = viewModelScope.launch {
            // 每次获取评论回复时，都会重新加载
            _videoReplyStateFlow.value = UiState.Loading
            CommentRepository.getCommentReply(commentId).collect { state ->
                _videoReplyStateFlow.value = state
                _videoReplyFlow.update { prevList ->
                    when (state) {
                        is UiState.Success -> state.data.videoComment
                        is UiState.Loading -> emptyList()
                        else -> prevList
                    }
                }
            }
        }
    }

    fun postComment(
        currentUserId: String,
        targetUserId: String,
        type: String,
        text: String,
    ) {
        viewModelScope.launch {
            CommentRepository.postComment(csrfToken, currentUserId, targetUserId, type, text)
                .collect { state ->
                    _postCommentFlow.emit(state)
                    // 網站響應直接帶新評論，本地插入到列表頂部（與網頁前端一致），
                    // 不再重新拉取——評論超過一批（100 條）時新評論不一定在第一頁，
                    // 盲目刷新反而看不到自己的評論，還會丟掉已加載的分頁。
                    val newComment = (state as? UiState.Success)?.data?.comment
                    if (newComment != null) {
                        _videoCommentFlow.update { prev ->
                            val key = newComment.stableKey
                            if (prev.any { it.stableKey == key }) {
                                prev
                            } else {
                                listOf(newComment) + prev
                            }
                        }
                    }
                }
        }
    }

    fun postReply(
        replyCommentId: String,
        text: String,
    ) {
        viewModelScope.launch {
            CommentRepository.postCommentReply(csrfToken, replyCommentId, text)
                .collect { state ->
                    _postReplyFlow.emit(state)
                    val result = (state as? UiState.Success)?.data ?: return@collect
                    // 新回覆直接插入子評論列表末尾
                    result.comment?.let { newReply ->
                        _videoReplyFlow.update { prev ->
                            if (prev.any { it.stableKey == newReply.stableKey }) {
                                prev
                            } else {
                                prev + newReply
                            }
                        }
                    }
                    // 父評論的「查看 N 則回覆」+1
                    result.parentCommentId?.let { parentId ->
                        _videoCommentFlow.update { prev ->
                            prev.map { comment ->
                                if (comment.replyTargetIdOrNull == parentId) {
                                    comment.copy(
                                        hasMoreReplies = true,
                                        replyCount = (comment.replyCount ?: 0) + 1,
                                    )
                                } else {
                                    comment
                                }
                            }
                        }
                    }
                }
        }
    }

    fun likeComment(
        isPositive: Boolean, commentPosition: Int,
        comment: VideoComments.VideoComment, likeCommentStatus: Boolean = false,
        unlikeCommentStatus: Boolean = false,
    ) = likeCommentInternal(
        CommentPlace.COMMENT, isPositive, commentPosition,
        comment, likeCommentStatus, unlikeCommentStatus
    )

    fun likeChildComment(
        isPositive: Boolean, commentPosition: Int,
        comment: VideoComments.VideoComment, likeCommentStatus: Boolean = false,
        unlikeCommentStatus: Boolean = false,
    ) = likeCommentInternal(
        CommentPlace.CHILD_COMMENT, isPositive, commentPosition,
        comment, likeCommentStatus, unlikeCommentStatus
    )

    private fun likeCommentInternal(
        commentPlace: CommentPlace,
        isPositive: Boolean,
        commentPosition: Int,
        comment: VideoComments.VideoComment,
        likeCommentStatus: Boolean = false,
        unlikeCommentStatus: Boolean = false,
    ) {
        viewModelScope.launch {
            CommentRepository.likeComment(
                csrfToken,
                commentPlace,
                comment.post.foreignId,
                isPositive,
                comment.post.commentLikesCount ?: 0,
                comment.post.commentLikesSum ?: 0,
                likeCommentStatus,
                unlikeCommentStatus,
                commentPosition, comment
            ).collect { argState ->
                _commentLikeFlow.emit(argState)
                if (argState is UiState.Success) {
                    when (commentPlace) {
                        CommentPlace.COMMENT -> _videoCommentFlow.update { prevList ->
                            prevList.map { item ->
                                if (item.stableKey == comment.stableKey) {
                                    item.handleCommentLike(argState.data)
                                } else {
                                    item
                                }
                            }
                        }

                        CommentPlace.CHILD_COMMENT -> _videoReplyFlow.update { prevList ->
                            prevList.map { item ->
                                if (item.stableKey == comment.stableKey) {
                                    item.handleCommentLike(argState.data)
                                } else {
                                    item
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun VideoComments.VideoComment.handleCommentLike(
        args: VideoCommentArgs,
    ) = if (args.isPositive) {
        this.incLikesCount(cancel = post.likeCommentStatus)
    } else {
        this.decLikesCount(cancel = post.unlikeCommentStatus)
    }

    fun handleCommentLike(args: VideoCommentArgs) {
        if (args.isPositive) {
            if (args.comment.post.likeCommentStatus) {
                SonnerToast.success(R.string.cancel_thumb_up_success)
            } else {
                SonnerToast.success(R.string.thumb_up_success)
            }
        } else {
            if (args.comment.post.unlikeCommentStatus) {
                SonnerToast.success(R.string.cancel_thumb_down_success)
            } else {
                SonnerToast.success(R.string.thumb_down_success)
            }
        }
    }

    fun reportComment(
        reason: String,
        currentUserId: String?,
        redirectUrl: String,
        reportableType: String?,
        reportableId: String?
    ){
        viewModelScope.launch {
            LogUtil.i("ReportComment", "csrfToken:${csrfToken}")
            CommentRepository.reportComment(
                csrfToken = csrfToken,
                reason = reason,
                currentUserId = currentUserId,
                redirectUrl = redirectUrl,
                reportableType = reportableType,
                reportableId = reportableId
            ).collect { state ->
                when(state){
                    is UiState.Error -> {
                        _reportMessage.emit(
                            Message(
                                R.string.report_failed,
                                listOf(state.throwable.toUiMessage(applicationContext))
                            )
                        )
                    }
                    UiState.Loading -> {

                    }
                    UiState.Empty -> {

                    }
                    is UiState.Success<*> -> {
                        _reportMessage.emit(Message(R.string.report_success))
                    }
                }
            }
        }
    }
    fun clearVideoReplyList() { _videoReplyFlow.value = emptyList() }
}
