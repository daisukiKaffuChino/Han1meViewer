package io.github.daisukikaffuchino.han1meviewer.logic

import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeInfo
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationDropdown
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeNotificationPage
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimePreview
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeSearchResult
import io.github.daisukikaffuchino.han1meviewer.logic.model.HanimeVideo
import io.github.daisukikaffuchino.han1meviewer.logic.model.HomePage
import io.github.daisukikaffuchino.han1meviewer.logic.model.MyListItems
import io.github.daisukikaffuchino.han1meviewer.logic.model.MySubscriptions
import io.github.daisukikaffuchino.han1meviewer.logic.model.Playlists
import io.github.daisukikaffuchino.han1meviewer.logic.model.PostCommentResult
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserAccount
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserCommentHistoryPage
import io.github.daisukikaffuchino.han1meviewer.logic.model.VideoComments
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimeCommentParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimeHomeParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimeListParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimeLoginParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimePlaylistParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimePreviewParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimeSearchParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimeSubscriptionParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimeUserParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.HanimeVideoParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.NotificationParser
import io.github.daisukikaffuchino.han1meviewer.logic.parser.UserCommentHistoryParser
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState

/**
 * @project Han1meViewer
 * @author Yenaly Liew
 * @time 2023/07/31 031 16:43
 */
object Parser {

    fun extractTokenFromLoginPage(body: String): String =
        HanimeLoginParser.extractTokenFromLoginPage(body)

    fun homePageVer2(body: String): UiState<HomePage> = HanimeHomeParser.parse(body)

    fun hanimeSearch(body: String): PagedUiState<HanimeSearchResult> = HanimeSearchParser.parse(body)

    fun hanimeVideo(body: String): UiState<HanimeVideo> = HanimeVideoParser.parse(body)

    fun hanimePreview(body: String): UiState<HanimePreview> = HanimePreviewParser.parse(body)

    fun hanimePreviewFromSearch(list: List<HanimeInfo>): HanimePreview =
        HanimePreviewParser.fromSearch(list)

    fun myListItems(body: String): PagedUiState<MyListItems<HanimeInfo>> =
        HanimeListParser.myListItems(body)

    fun myPlayListItems(body: String): PagedUiState<MyListItems<HanimeInfo>> =
        HanimeListParser.myPlayListItems(body)

    fun onlineWatchHistoryItems(body: String): PagedUiState<MyListItems<HanimeInfo>> =
        HanimeListParser.onlineWatchHistoryItems(body)

    fun userAccountPage(body: String): UiState<UserAccount> = HanimeUserParser.userAccountPage(body)

    fun playlists(body: String): UiState<Playlists> = HanimePlaylistParser.playlists(body)

    fun comments(body: String): UiState<VideoComments> = HanimeCommentParser.comments(body)

    fun commentsPage(body: String): UiState<VideoComments> = HanimeCommentParser.commentsPage(body)

    fun commentReply(body: String): UiState<VideoComments> = HanimeCommentParser.commentReply(body)

    fun notifications(body: String, requestedPage: Int): UiState<HanimeNotificationPage> =
        NotificationParser.parsePage(body, requestedPage)

    fun notificationDropdown(body: String): UiState<HanimeNotificationDropdown> =
        NotificationParser.parseDropdown(body)

    fun userCommentHistory(body: String, requestedPage: Int): UiState<UserCommentHistoryPage> =
        UserCommentHistoryParser.parse(body, requestedPage)

    fun postCommentResponse(body: String): UiState<PostCommentResult> =
        HanimeCommentParser.postCommentResponse(body)

    fun postReplyResponse(body: String): UiState<PostCommentResult> =
        HanimeCommentParser.postReplyResponse(body)

    fun reportCommentResponse(body: String): UiState<String> =
        HanimeCommentParser.reportCommentResponse(body)

    fun getMySubscriptions(body: String): UiState<MySubscriptions> =
        HanimeSubscriptionParser.getMySubscriptions(body)
}
