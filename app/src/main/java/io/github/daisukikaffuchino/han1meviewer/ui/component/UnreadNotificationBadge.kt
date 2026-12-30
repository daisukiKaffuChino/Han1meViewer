package io.github.daisukikaffuchino.han1meviewer.ui.component

import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 与网站一致：1–99 显示数字，超过 99 显示 99+。 */
fun formatUnreadNotificationCount(count: Int): String =
    if (count > 99) "99+" else count.coerceAtLeast(0).toString()

/**
 * 图标右上角的未读消息角标，计数为 0 时不绘制。
 */
@Composable
fun UnreadNotificationBadge(
    count: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BadgedBox(
        modifier = modifier,
        badge = {
            if (count > 0) {
                val horizontalOffset = when {
                    count > 99 -> 8.dp
                    count >= 10 -> 6.dp
                    else -> 4.dp
                }
                Badge(
                    modifier = Modifier.offset(x = horizontalOffset, y = (-4).dp),
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ) {
                    Text(formatUnreadNotificationCount(count))
                }
            }
        },
    ) {
        content()
    }
}

/**
 * 行内未读计数角标（用于侧边抽屉项与账号页入口）。
 */
@Composable
fun UnreadNotificationCountBadge(
    count: Int,
    modifier: Modifier = Modifier,
) {
    if (count <= 0) return
    Badge(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
    ) {
        Text(formatUnreadNotificationCount(count))
    }
}
