package io.github.daisukikaffuchino.han1meviewer.logic.network

import io.github.daisukikaffuchino.han1meviewer.GETCHU_BASE_URL
import io.github.daisukikaffuchino.han1meviewer.HANIME_BASE_URL
import io.github.daisukikaffuchino.han1meviewer.logic.network.service.GetchuService
import io.github.daisukikaffuchino.han1meviewer.logic.network.service.HanimeBaseService
import io.github.daisukikaffuchino.han1meviewer.logic.network.service.HanimeCommentService
import io.github.daisukikaffuchino.han1meviewer.logic.network.service.HanimeMyListService
import io.github.daisukikaffuchino.han1meviewer.logic.network.service.HanimeNotificationService
import io.github.daisukikaffuchino.han1meviewer.logic.network.service.HanimeSubscriptionService

/**
 * @project Hanime1
 * @author Yenaly Liew
 * @time 2022/06/08 008 22:35
 */
object HanimeNetwork {
    @Volatile
    var hanimeService = _hanimeService
        private set
    @Volatile
    var getchuService = _getchuService
        private set
    @Volatile
    var commentService = _commentService
        private set
    @Volatile
    var myListService = _myListService
        private set
    @Volatile
    var subscriptionService = _subscriptionService
        private set
    @Volatile
    var notificationService = _notificationService
        private set

    private val _hanimeService
        get() = ServiceCreator.create<HanimeBaseService>(HANIME_BASE_URL)

    private val _getchuService
        get() = ServiceCreator.createGetchu<GetchuService>(GETCHU_BASE_URL)

    private val _commentService
        get() = ServiceCreator.create<HanimeCommentService>(HANIME_BASE_URL)

    private val _myListService
        get() = ServiceCreator.create<HanimeMyListService>(HANIME_BASE_URL)

    private val _subscriptionService
        get() = ServiceCreator.create<HanimeSubscriptionService>(HANIME_BASE_URL)

    private val _notificationService
        get() = ServiceCreator.create<HanimeNotificationService>(HANIME_BASE_URL)

    fun rebuildNetwork() {
        ServiceCreator.rebuildOkHttpClient()
        hanimeService = _hanimeService
        getchuService = _getchuService
        commentService = _commentService
        myListService = _myListService
        subscriptionService = _subscriptionService
        notificationService = _notificationService
    }
}
