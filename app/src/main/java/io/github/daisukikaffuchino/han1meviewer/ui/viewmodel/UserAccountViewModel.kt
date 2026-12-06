package io.github.daisukikaffuchino.han1meviewer.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.repository.AccountRepository
import io.github.daisukikaffuchino.han1meviewer.logic.exception.NotLoggedInException
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserAccount
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserAccountAction
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserAccountActionEvent
import io.github.daisukikaffuchino.han1meviewer.logic.model.UserAccountSubmittingState
import io.github.daisukikaffuchino.han1meviewer.logic.state.UiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

class UserAccountViewModel : ViewModel() {

    private val _accountState = MutableStateFlow<UiState<UserAccount>>(UiState.Loading)
    val accountState = _accountState.asStateFlow()

    private val _actionFlow = MutableSharedFlow<UserAccountActionEvent>()
    val actionFlow = _actionFlow.asSharedFlow()

    private val _submittingState = MutableStateFlow(UserAccountSubmittingState.Idle)
    val submittingState = _submittingState.asStateFlow()

    private var loadAccountJob: Job? = null

    fun loadAccount(forceReload: Boolean = false) {
        if (!forceReload && _accountState.value is UiState.Success) return
        val userId = SettingsRepository.savedUserId
        if (userId.isBlank()) {
            loadAccountJob?.cancel()
            _accountState.value = UiState.Error(
                NotLoggedInException()
            )
            return
        }
        loadAccountJob?.cancel()
        loadAccountJob = viewModelScope.launch {
            _accountState.value = UiState.Loading
            AccountRepository.getUserAccountPage(userId).collect { state ->
                _accountState.value = state
            }
        }
    }

    fun updateProfile(name: String) {
        val account = (_accountState.value as? UiState.Success)?.data ?: return
        if (_submittingState.value != UserAccountSubmittingState.Idle) return
        viewModelScope.launch {
            _submittingState.value = UserAccountSubmittingState.UpdatingProfile
            try {
                AccountRepository.updateUserAccountProfile(
                    userId = account.userId,
                    csrfToken = account.csrfToken,
                    name = name,
                ).collect { state ->
                    _actionFlow.emit(UserAccountActionEvent(UserAccountAction.ProfileUpdated, state))
                    if (state is UiState.Success) {
                        loadAccount(forceReload = true)
                    }
                }
            } finally {
                _submittingState.value = UserAccountSubmittingState.Idle
            }
        }
    }

    fun updatePassword(oldPassword: String, newPassword: String, newPasswordConfirm: String) {
        val account = (_accountState.value as? UiState.Success)?.data ?: return
        if (_submittingState.value != UserAccountSubmittingState.Idle) return
        viewModelScope.launch {
            _submittingState.value = UserAccountSubmittingState.UpdatingPassword
            try {
                AccountRepository.updateUserAccountPassword(
                    userId = account.userId,
                    csrfToken = account.csrfToken,
                    oldPassword = oldPassword,
                    newPassword = newPassword,
                    newPasswordConfirm = newPasswordConfirm,
                ).collect { state ->
                    _actionFlow.emit(UserAccountActionEvent(UserAccountAction.PasswordUpdated, state))
                }
            } finally {
                _submittingState.value = UserAccountSubmittingState.Idle
            }
        }
    }

    fun updateAvatar(avatarFile: File): Boolean {
        val account = (_accountState.value as? UiState.Success)?.data ?: return false
        if (_submittingState.value != UserAccountSubmittingState.Idle) return false
        viewModelScope.launch {
            _submittingState.value = UserAccountSubmittingState.UpdatingAvatar
            try {
                AccountRepository.updateUserAccountAvatar(
                    userId = account.userId,
                    csrfToken = account.csrfToken,
                    avatarFile = avatarFile,
                ).collect { state ->
                    _actionFlow.emit(UserAccountActionEvent(UserAccountAction.AvatarUpdated, state))
                    if (state is UiState.Success) {
                        loadAccount(forceReload = true)
                    }
                }
            } finally {
                _submittingState.value = UserAccountSubmittingState.Idle
            }
        }
        return true
    }
}
