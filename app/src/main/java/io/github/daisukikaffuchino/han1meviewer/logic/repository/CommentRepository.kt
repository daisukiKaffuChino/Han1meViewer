package io.github.daisukikaffuchino.han1meviewer.logic.repository

import io.github.daisukikaffuchino.han1meviewer.logic.Parser
import io.github.daisukikaffuchino.han1meviewer.logic.model.CommentPlace
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryFilter
import io.github.daisukikaffuchino.han1meviewer.logic.model.VideoCommentArgs
import io.github.daisukikaffuchino.han1meviewer.logic.model.VideoComments
import io.github.daisukikaffuchino.han1meviewer.logic.network.HanimeApi
import io.github.daisukikaffuchino.han1meviewer.logic.network.websiteIOFlow
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import io.github.daisukikaffuchino.utils.LogUtil

/**
 * 评论 / 回复 / 点赞 / 检举。
 */
object CommentRepository {

    fun getComments(type: String, code: String, offset: Int? = null) = websiteIOFlow(
        request = { HanimeApi.getComments(type, code, offset) },
        action = if (offset == null) Parser::comments else Parser::commentsPage
    )

    fun getCommentReply(commentId: String) = websiteIOFlow(
        request = { HanimeApi.getCommentReply(commentId) },
        action = Parser::commentReply
    )

    fun getUserCommentHistory(
        userId: String,
        filter: UserCommentHistoryFilter,
        page: Int,
    ) = websiteIOFlow(
        request = { HanimeApi.getUserCommentHistory(userId, filter.queryValue, page) },
        action = { Parser.userCommentHistory(it, page) }
    )

    fun postComment(
        csrfToken: String?,
        currentUserId: String,
        targetUserId: String,
        type: String,
        text: String,
    ) = websiteIOFlow(
        request = {
            HanimeApi.postComment(
                csrfToken, currentUserId,
                targetUserId, type, text
            )
        }
    ) {
        LogUtil.d("post_comment_body", it)
        // 響應帶新評論渲染 HTML 與新總數，本地插入而不再盲目刷新
        Parser.postCommentResponse(it)
    }

    fun postCommentReply(
        csrfToken: String?,
        replyCommentId: String,
        text: String,
    ) = websiteIOFlow(
        request = {
            HanimeApi.postCommentReply(
                csrfToken, replyCommentId, text
            )
        }
    ) {
        LogUtil.d("post_comment_reply_body", it)
        Parser.postReplyResponse(it)
    }

    fun likeComment(
        csrfToken: String?,
        commentPlace: CommentPlace,
        foreignId: String?,
        isPositive: Boolean, // 你選擇的是讚還是踩，1是讚，0是踩
        commentLikesCount: Int,
        commentLikesSum: Int,
        likeCommentStatus: Boolean, // 你之前有沒有點過讚，1是0否
        unlikeCommentStatus: Boolean, // 你之前有沒有點過踩，1是0否
        commentPosition: Int, comment: VideoComments.VideoComment,
    ) = websiteIOFlow(
        request = {
            HanimeApi.likeComment(
                csrfToken, commentPlace.value, foreignId,
                isPositive,
                commentLikesCount, commentLikesSum,
                likeCommentStatus,
                unlikeCommentStatus
            )
        }
    ) {
        LogUtil.d("like_comment_body", it)
        return@websiteIOFlow UiState.Success(
            VideoCommentArgs(
                commentPosition, isPositive, comment
            )
        )
    }

    fun reportComment(
        csrfToken: String?,
        reason: String,
        currentUserId: String?,
        redirectUrl: String,
        reportableType: String?,
        reportableId: String?
    ) = websiteIOFlow(
        request = {
            HanimeApi.submitReport(
                userId = currentUserId,
                csrfToken = csrfToken,
                redirectUrl = redirectUrl,
                reportableId = reportableId,
                reportableType = reportableType,
                reason = reason
            )
        },
        action = Parser::reportCommentResponse
    )
}
