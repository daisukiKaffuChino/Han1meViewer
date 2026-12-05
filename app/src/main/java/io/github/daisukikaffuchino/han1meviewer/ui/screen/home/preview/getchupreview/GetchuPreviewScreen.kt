package io.github.daisukikaffuchino.han1meviewer.ui.screen.home.preview.getchupreview

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.state.PagedUiState
import io.github.daisukikaffuchino.han1meviewer.logic.state.dataOrNull
import io.github.daisukikaffuchino.han1meviewer.logic.state.isFirstPageEmpty
import io.github.daisukikaffuchino.han1meviewer.logic.state.isFirstPageError
import io.github.daisukikaffuchino.han1meviewer.logic.state.isFirstPageLoading
import io.github.daisukikaffuchino.han1meviewer.ui.component.IconButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.HanimeDropdownMenu
import io.github.daisukikaffuchino.han1meviewer.ui.component.PageContent
import io.github.daisukikaffuchino.han1meviewer.ui.component.appbar.HanimeScaffold
import io.github.daisukikaffuchino.han1meviewer.ui.preview.ComponentPreview
import io.github.daisukikaffuchino.han1meviewer.ui.screen.rememberRandomLoadingHint
import io.github.daisukikaffuchino.han1meviewer.util.toNetworkErrorMessageRes
import io.github.daisukikaffuchino.han1meviewer.ui.component.HapticTextButton as TextButton

@Composable
fun GetchuPreviewScreen(
    onBack: () -> Unit,
    onNavigateToDetail: (String) -> Unit,
    viewModel: GetchuPreviewViewModel,
) {
    var dateCode by rememberSaveable { mutableStateOf(currentGetchuDateCode()) }
    var monthMenuExpanded by rememberSaveable { mutableStateOf(false) }
    val currentMonthCode = remember { currentGetchuDateCode() }
    val state = viewModel.previewFlow.collectAsStateWithLifecycle().value
    val dateLabel = remember(dateCode) { getchuDateLabel(dateCode) }
    val monthOptions = remember(currentMonthCode) { getchuMonthOptions(currentMonthCode) }
    val loadingHint = rememberRandomLoadingHint()
    val isInspectionMode = LocalInspectionMode.current
    val imageLoader = rememberGetchuImageLoader()
    LaunchedEffect(dateCode, isInspectionMode) {
        if (!isInspectionMode) viewModel.getPreview(dateCode)
    }

    HanimeScaffold(
            title = {
                Box(modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { monthMenuExpanded = true }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = dateLabel,
                                modifier = Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_drop_down),
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    HanimeDropdownMenu(
                        expanded = monthMenuExpanded,
                        onDismissRequest = { monthMenuExpanded = false },
                        modifier = Modifier.heightIn(max = 360.dp),
                    ) {
                        monthOptions.forEach { optionDateCode ->
                            DropdownMenuItem(
                                text = { Text(getchuDateLabel(optionDateCode)) },
                                onClick = {
                                    dateCode = optionDateCode
                                    monthMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            },
            onBack = onBack,
            actions = {
                IconButton(onClick = { dateCode = shiftGetchuMonthCode(dateCode, -1) }) {
                    Icon(painterResource(R.drawable.ic_chevron_left), null)
                }
                IconButton(onClick = { dateCode = shiftGetchuMonthCode(dateCode, 1) }) {
                    Icon(painterResource(R.drawable.ic_chevron_right), null)
                }
            },
        ) {
            PageContent(
            isLoading = state.isFirstPageLoading,
            isError = state.isFirstPageError,
            isEmpty = state.isFirstPageEmpty || state.dataOrNull?.groups?.isEmpty() == true,
            errorMessage = (state as? PagedUiState.Error)?.throwable?.toNetworkErrorMessageRes()?.let {
                stringResource(it)
            } ?: "",
            onRetry = { if (!isInspectionMode) viewModel.getPreview(dateCode) },
            modifier = Modifier.fillMaxSize(),
            loadingMessage = loadingHint
            ) {
                state.dataOrNull?.let { preview ->
                    GetchuPreviewContent(
                        preview = preview,
                        onOpenDetail = onNavigateToDetail,
                        imageLoader = imageLoader
                    )
                }
            }
        }
}

@SuppressLint("ViewModelConstructorInComposable")
@Preview
@Composable
private fun GetchuPreviewScreenPreview() {
    ComponentPreview {
        GetchuPreviewScreen(
            onBack = {},
            onNavigateToDetail = { _ -> },
            viewModel = GetchuPreviewViewModel()
        )
    }
}
