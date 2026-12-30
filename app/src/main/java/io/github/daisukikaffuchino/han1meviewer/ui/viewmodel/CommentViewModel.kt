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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * @project Han1meViewer
 * @author Yenaly Liew
 * @time 2022/06/28 028 14:18
 */
class CommentViewModel : ViewModel() {

    data class CommentAnchor(
        val commentId: String,
        val replyId: String? = null,
    )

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
    private val _isLoadingMoreComments = MutableStateFlow(false)
    private var lastLoadMoreFailed = false
    private var loadMoreToken = 0L
    private var loadMoreJob: Job? = null
    private var replyRequestJob: Job? = null
    private var currentReplyCommentId: String? = null

    private val _focusReady = MutableStateFlow<CommentAnchor?>(null)

    /** 已确认主评论（必要时连同回复目标）存在，等待评论页滚动并高亮。 */
    val focusReady: StateFlow<CommentAnchor?> = _focusReady.asStateFlow()

    private var focusJob: Job? = null
    private var lastFocusAnchor: CommentAnchor? = null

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

    /**
     * 定位到指定主评论；若带 [replyId]，评论页会在找到父评论后打开回复面板并定位子回复。
     *
     * 主评论按网站游标分批加载，目标可能不在首批，这里逐批拉取直到找到目标或无更多分页。
     */
    fun focusComment(commentId: String, replyId: String? = null) {
        val anchor = CommentAnchor(commentId, replyId?.takeIf { it.isNotBlank() })
        // 屏幕旋转会重跑进场 effect，不能因为同一条路由就再次抢滚动位置。
        if (anchor == lastFocusAnchor) return
        lastFocusAnchor = anchor
        _focusReady.value = null
        focusJob?.cancel()
        focusJob = viewModelScope.launch {
            if (loadCommentsUntilContains(commentId)) {
                _focusReady.value = anchor
            } else {
                SonnerToast.warning(R.string.comment_target_not_found)
            }
        }
    }

    fun consumeFocus() {
        _focusReady.value = null
    }

    fun onFocusTargetMissing() {
        _focusReady.value = null
        SonnerToast.warning(R.string.comment_target_not_found)
    }

    private suspend fun loadCommentsUntilContains(commentId: String): Boolean {
        while (true) {
            when (_videoCommentStateFlow.value) {
                is UiState.Loading -> {
                    _videoCommentStateFlow.first { it !is UiState.Loading }
                    continue
                }

                is UiState.Success -> {
                    if (_videoCommentFlow.value.any { it.matchesCommentId(commentId) }) return true
                    if (_isLoadingMoreComments.value) {
                        _isLoadingMoreComments.first { !it }
                        continue
                    }
                    if (!_hasMoreComments.value || nextCommentOffset == null) return false
                    loadMoreComments()
                    _isLoadingMoreComments.first { !it }
                    if (lastLoadMoreFailed) return false
                }

                // 网络错误时页面已有错误与重试入口；保留这次定位，等用户重试成功后继续。
                is UiState.Error -> _videoCommentStateFlow.first { it !is UiState.Error }
                is UiState.Empty -> return false
            }
        }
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
        focusJob?.cancel()
        focusJob = null
        _focusReady.value = null
        lastFocusAnchor = null
        commentRequestJob?.cancel()
        commentRequestJob = null
        loadMoreToken++
        loadMoreJob?.cancel()
        loadMoreJob = null
        _isLoadingMoreComments.value = false
        lastLoadMoreFailed = false
        _hasMoreComments.value = false
        nextCommentOffset = null
        _videoCommentFlow.value = emptyList()
    }

    fun getComment(type: String, code: String) {
        if (code != lastCommentCode) {
            focusJob?.cancel()
            focusJob = null
            _focusReady.value = null
            lastFocusAnchor = null
        }
        lastCommentCode = code
        currentCommentType = type
        _hasMoreComments.value = false
        nextCommentOffset = null
        commentRequestJob?.cancel()
        loadMoreToken++
        loadMoreJob?.cancel()
        loadMoreJob = null
        _isLoadingMoreComments.value = false
        lastLoadMoreFailed = false
        commentRequestJob = viewModelScope.launch {
            _videoCommentStateFlow.value = UiState.Loading
            CommentRepository.getComments(type, code).collect { state ->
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
                // 先更新列表与分页状态，再发射 UiState，保证 focusComment 唤醒时立即可见。
                _videoCommentStateFlow.value = state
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
        if (!_hasMoreComments.value || _isLoadingMoreComments.value) return
        val offset = nextCommentOffset ?: return
        val token = ++loadMoreToken
        lastLoadMoreFailed = false
        _isLoadingMoreComments.value = true
        loadMoreJob = viewModelScope.launch {
            try {
                CommentRepository.getComments(type, code, offset).collect { state ->
                    if (loadMoreToken != token || lastCommentCode != code || currentCommentType != type) {
                        return@collect
                    }
                    when (state) {
                        is UiState.Success -> {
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

                        is UiState.Error -> {
                            lastLoadMoreFailed = true
                        }

                        else -> Unit
                    }
                }
            } finally {
                if (loadMoreToken == token) {
                    _isLoadingMoreComments.value = false
                }
            }
        }
    }

    fun updateComments(comments: List<VideoComments.VideoComment>) {
        _videoCommentFlow.update { comments }
    }

    /**
     * 定位回复前先清掉上一个父评论的回复，避免回复面板拿到旧列表后误判目标不存在。
     * 实际请求仍由回复面板进场时的 [getCommentReply] 发起。
     */
    fun prepareCommentReply(commentId: String) {
        if (currentReplyCommentId == commentId && _videoReplyStateFlow.value is UiState.Success) return
        replyRequestJob?.cancel()
        replyRequestJob = null
        currentReplyCommentId = null
        _videoReplyStateFlow.value = UiState.Loading
        _videoReplyFlow.value = emptyList()
    }

    fun getCommentReply(commentId: String) {
        replyRequestJob?.cancel()
        currentReplyCommentId = commentId
        replyRequestJob = viewModelScope.launch {
            // 每次获取评论回复时，都会重新加载
            _videoReplyStateFlow.value = UiState.Loading
            CommentRepository.getCommentReply(commentId).collect { state ->
                if (currentReplyCommentId != commentId) return@collect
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
    fun clearVideoReplyList() {
        replyRequestJob?.cancel()
        replyRequestJob = null
        currentReplyCommentId = null
        _videoReplyFlow.value = emptyList()
    }
}
