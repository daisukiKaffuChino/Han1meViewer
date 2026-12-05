package io.github.daisukikaffuchino.han1meviewer.logic.model

/** [DTO] 网页解析产物（账号页）。 */
data class UserAccount(
    val csrfToken: String?,
    val avatarUrl: String,
    val username: String,
    val email: String,
    val userId: String,
    val joinedLabel: String?,
    val subscriberCount: Int,
    val videoCount: Int,
    // 2026-11 网站改版后 email 输入框为 disabled 只读，默认 true 兼容旧版
    val emailEditable: Boolean = true,
)

enum class UserAccountAction {
    ProfileUpdated,
    PasswordUpdated,
    AvatarUpdated,
}

enum class UserAccountSubmittingState {
    Idle,
    UpdatingProfile,
    UpdatingPassword,
    UpdatingAvatar,
}

data class UserAccountActionEvent(
    val action: UserAccountAction,
    val state: io.github.daisukikaffuchino.han1meviewer.logic.state.UiState<Unit>,
)
