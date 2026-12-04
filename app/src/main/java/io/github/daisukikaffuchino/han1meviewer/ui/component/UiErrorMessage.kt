package io.github.daisukikaffuchino.han1meviewer.ui.component

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.util.toUiMessage

/**
 * 用户可见的错误文案（Compose 版本）。
 *
 * 具体规则见 [io.github.daisukikaffuchino.han1meviewer.util.toUiMessage]。
 */
@Composable
fun Throwable.toUiMessage(@StringRes fallbackResId: Int = R.string.home_error_generic): String =
    toUiMessage(LocalContext.current, fallbackResId)
