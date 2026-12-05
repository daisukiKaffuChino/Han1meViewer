package io.github.daisukikaffuchino.han1meviewer.ui.screen.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.daisukikaffuchino.han1meviewer.HanimeConstants.HANIME_HOSTNAME
import io.github.daisukikaffuchino.han1meviewer.R
import io.github.daisukikaffuchino.han1meviewer.logic.SettingsRepository
import io.github.daisukikaffuchino.han1meviewer.logic.network.DohConfig
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.ConscryptEch
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.EchDiagnosticReport
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.EchDiagnostics
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.EchDoh
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.EchHandshakeStatus
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.EchLog
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.EchLogEntry
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.EchLogLevel
import io.github.daisukikaffuchino.han1meviewer.logic.network.ech.EchTransportPolicy
import io.github.daisukikaffuchino.han1meviewer.ui.component.HapticButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.HapticTextButton
import io.github.daisukikaffuchino.han1meviewer.ui.component.SettingInfoItem
import io.github.daisukikaffuchino.han1meviewer.ui.component.SettingsSectionTitle
import io.github.daisukikaffuchino.han1meviewer.ui.theme.HanimeDefaults
import io.github.daisukikaffuchino.utils.SonnerToast
import io.github.daisukikaffuchino.utils.rememberCopyTextToClipboard
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val LOG_HEADER_ITEM_COUNT = 1

enum class EchTestPanel {
    Debug,
    Logs,
}

@Composable
fun EchTestScreen(
    initialHost: String,
) {
    var host by rememberSaveable(initialHost) { mutableStateOf(initialHost) }
    var isRunning by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<EchDiagnosticReport?>(null) }
    var selectedPanel by rememberSaveable { mutableStateOf(EchTestPanel.Debug) }
    var conscryptReady by remember { mutableStateOf(ConscryptEch.ready) }
    val logs by EchLog.entries.collectAsState()
    val settings by SettingsRepository.settings.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()) }
    val copyTextToClipboard = rememberCopyTextToClipboard()
    val quickTargets = remember(initialHost) {
        listOf(
            initialHost,
            EchDoh.LIVE_SOURCE_HOST,
            HANIME_HOSTNAME[0],
            HANIME_HOSTNAME[3],
        ).filter { it.isNotBlank() }.distinct()
    }

    LaunchedEffect(selectedPanel, logs.size) {
        if (selectedPanel == EchTestPanel.Logs && logs.isNotEmpty()) {
            listState.animateScrollToItem(LOG_HEADER_ITEM_COUNT + logs.lastIndex)
        }
    }

    val logsTabTitle = if (logs.isEmpty()) {
        stringResource(R.string.ech_logs)
    } else {
        "${stringResource(R.string.ech_logs)} (${logs.size})"
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = HanimeDefaults.Corners.large,
        color = HanimeDefaults.Colors.pageSurface,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = selectedPanel.ordinal) {
                Tab(
                    selected = selectedPanel == EchTestPanel.Debug,
                    onClick = { selectedPanel = EchTestPanel.Debug },
                    text = { Text(stringResource(R.string.debug)) },
                )
                Tab(
                    selected = selectedPanel == EchTestPanel.Logs,
                    onClick = { selectedPanel = EchTestPanel.Logs },
                    text = { Text(logsTabTitle) },
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                when (selectedPanel) {
                    EchTestPanel.Debug -> EchDebugPanel(
                        host = host,
                        quickTargets = quickTargets,
                        onHostChange = { host = it.trim() },
                        conscryptReady = conscryptReady,
                        useEch = settings.useEch,
                        useDoH = settings.useDoH,
                        isProxyRoute = EchTransportPolicy.isProxyRoute(settings.proxyType.id),
                        dohEndpoint = DohConfig.probeUrl(),
                        report = report,
                        isRunning = isRunning,
                        onClearCache = {
                            EchDoh.invalidateAll()
                            SonnerToast.info(R.string.ech_cache_cleared)
                        },
                        onRunTest = {
                            if (!isRunning) {
                                isRunning = true
                                coroutineScope.launch {
                                    report = runCatching { EchDiagnostics.run(host) }
                                        .getOrElse { throwable ->
                                            EchLog.e(
                                                "HY-ECH-TEST",
                                                "Unexpected failure: ${throwable.message}",
                                            )
                                            EchDiagnosticReport(
                                                host = host,
                                                dohEndpoint = DohConfig.probeUrl(),
                                                resolvedAddresses = emptyList(),
                                                systemDnsAddresses = emptyList(),
                                                dnsMismatchDetected = false,
                                                echConfigBytes = 0,
                                                echConfigSource = null,
                                                handshakeStatus = EchHandshakeStatus.Rejected,
                                                handshakeProtocol = "",
                                                handshakeElapsedMillis = 0L,
                                                handshakeDetail = throwable.message
                                                    ?: throwable.javaClass.simpleName,
                                                plainTlsReachable = null,
                                                httpStatus = 0,
                                                httpProtocol = "",
                                                httpElapsedMillis = 0L,
                                                error = throwable.message
                                                    ?: throwable.javaClass.simpleName,
                                            )
                                        }
                                    conscryptReady = ConscryptEch.ready
                                    isRunning = false
                                }
                            }
                        },
                    )

                    EchTestPanel.Logs -> EchLogPanel(
                        logs = logs,
                        listState = listState,
                        timeFormat = timeFormat,
                        onCopyLogs = {
                            val text = logs.joinToString("\n") { entry ->
                                "${timeFormat.format(Date(entry.timestampMillis))} " +
                                    "[${entry.level.name.uppercase()}] ${entry.tag}: ${entry.message}"
                            }
                            copyTextToClipboard(text)
                            SonnerToast.success(R.string.copy_to_clipboard)
                        },
                        onClearLogs = EchLog::clear,
                    )
                }
            }
        }
    }
}

@Composable
private fun EchDebugPanel(
    host: String,
    quickTargets: List<String>,
    onHostChange: (String) -> Unit,
    conscryptReady: Boolean,
    useEch: Boolean,
    useDoH: Boolean,
    isProxyRoute: Boolean,
    dohEndpoint: String,
    report: EchDiagnosticReport?,
    isRunning: Boolean,
    onClearCache: () -> Unit,
    onRunTest: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(HanimeDefaults.Spacing.small),
    ) {
        item {
            SettingsSection(stringResource(R.string.ech_test_configuration)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(HanimeDefaults.Spacing.itemHorizontal),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = onHostChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.ech_test_host)) },
                        singleLine = true,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        quickTargets.forEach { target ->
                            FilterChip(
                                selected = host.equals(target, ignoreCase = true),
                                onClick = { onHostChange(target) },
                                label = { Text(target) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HapticButton(
                            onClick = onRunTest,
                            enabled = !isRunning,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_play_arrow),
                                contentDescription = null,
                            )
                            Text(
                                text = stringResource(
                                    if (isRunning) R.string.ech_test_running else R.string.run_ech_test,
                                ),
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                        HapticButton(
                            onClick = onClearCache,
                            enabled = !isRunning,
                            colors = ButtonDefaults.filledTonalButtonColors(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_refresh),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.ech_clear_cache))
                        }
                    }
                    if (isRunning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        report?.let { result ->
            item {
                EchVerdictBanner(report = result)
            }
            item {
                SettingsSection(stringResource(R.string.ech_test_status)) {
                    val handshakeSummary = buildString {
                        append(
                            when (result.handshakeStatus) {
                                EchHandshakeStatus.Accepted -> stringResource(R.string.ech_handshake_accepted)
                                EchHandshakeStatus.Unverified -> stringResource(R.string.ech_handshake_unverified)
                                EchHandshakeStatus.Rejected -> stringResource(R.string.ech_handshake_rejected)
                                EchHandshakeStatus.Skipped -> stringResource(R.string.ech_handshake_skipped)
                            },
                        )
                        if (result.handshakeProtocol.isNotEmpty()) {
                            append(" · ${result.handshakeProtocol}")
                        }
                        if (result.handshakeElapsedMillis > 0L) {
                            append(" · ${result.handshakeElapsedMillis} ms")
                        }
                        if (result.handshakeStatus != EchHandshakeStatus.Accepted &&
                            result.handshakeDetail.isNotBlank()
                        ) {
                            append("\n${result.handshakeDetail}")
                        }
                    }
                    SettingInfoItem(
                        title = stringResource(R.string.ech_handshake_result),
                        summary = handshakeSummary,
                        iconRes = R.drawable.ic_vpn_lock,
                    )
                    SettingInfoItem(
                        title = stringResource(R.string.ech_http_result),
                        summary = if (result.httpStatus > 0) {
                            "HTTP ${result.httpStatus} · ${result.httpProtocol} · ${result.httpElapsedMillis} ms"
                        } else {
                            result.error ?: stringResource(R.string.ech_empty_result)
                        },
                        iconRes = R.drawable.ic_speed,
                    )
                    SettingInfoItem(
                        title = stringResource(R.string.ech_doh_result),
                        summary = result.resolvedAddresses.joinToString().ifBlank {
                            stringResource(R.string.ech_empty_result)
                        },
                        iconRes = R.drawable.ic_dns,
                    )
                    val systemDnsSummary = if (result.systemDnsAddresses.isEmpty()) {
                        stringResource(R.string.ech_empty_result)
                    } else {
                        val badge = stringResource(
                            if (result.dnsMismatchDetected) {
                                R.string.ech_dns_mismatch_badge
                            } else {
                                R.string.ech_dns_match_badge
                            },
                        )
                        "${result.systemDnsAddresses.joinToString()}\n$badge"
                    }
                    SettingInfoItem(
                        title = stringResource(R.string.ech_system_dns_result),
                        summary = systemDnsSummary,
                        iconRes = R.drawable.ic_hosts,
                    )
                    SettingInfoItem(
                        title = stringResource(R.string.ech_config_result),
                        summary = result.echConfigSource,
                        valueText = if (result.echConfigBytes > 0) {
                            stringResource(R.string.ech_config_bytes, result.echConfigBytes)
                        } else {
                            stringResource(R.string.ech_empty_result)
                        },
                        iconRes = R.drawable.ic_code,
                    )
                    result.plainTlsReachable?.let { plainOk ->
                        SettingInfoItem(
                            title = stringResource(R.string.ech_plain_tls_result),
                            valueText = stringResource(
                                if (plainOk) R.string.ech_plain_tls_ok else R.string.ech_plain_tls_blocked,
                            ),
                            iconRes = R.drawable.ic_cert,
                        )
                    }
                }
            }
        }

        item {
            SettingsSection(stringResource(R.string.ech_environment)) {
                SettingInfoItem(
                    title = stringResource(R.string.ech_conscrypt_status),
                    summary = if (conscryptReady) ConscryptEch.versionString() else null,
                    valueText = stringResource(
                        if (conscryptReady) R.string.ech_ready else R.string.ech_not_ready,
                    ),
                    iconRes = R.drawable.ic_security_update,
                )
                SettingInfoItem(
                    title = stringResource(R.string.ech_toggle_status),
                    valueText = stringResource(if (useEch) R.string.ech_enabled else R.string.ech_disabled),
                    iconRes = R.drawable.ic_lock,
                )
                SettingInfoItem(
                    title = stringResource(R.string.ech_doh_endpoint),
                    summary = dohEndpoint,
                    valueText = stringResource(if (useDoH) R.string.ech_enabled else R.string.ech_disabled),
                    iconRes = R.drawable.ic_dns,
                )
                SettingInfoItem(
                    title = stringResource(R.string.ech_route_status),
                    summary = if (isProxyRoute) stringResource(R.string.ech_route_proxy) else null,
                    valueText = if (isProxyRoute) null else stringResource(R.string.ech_route_direct),
                    iconRes = R.drawable.ic_alt_route,
                )
            }
        }
    }
}

@Composable
private fun EchVerdictBanner(report: EchDiagnosticReport) {
    val isPartial = !report.successful && report.httpStatus > 0
    val containerColor = when {
        report.successful -> MaterialTheme.colorScheme.primaryContainer
        isPartial -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when {
        report.successful -> MaterialTheme.colorScheme.onPrimaryContainer
        isPartial -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onErrorContainer
    }
    val iconRes = when {
        report.successful -> R.drawable.ic_check_circle
        isPartial -> R.drawable.ic_warning
        else -> R.drawable.ic_error_outline
    }
    val title = when {
        report.successful -> stringResource(R.string.ech_verdict_passed)
        isPartial -> stringResource(R.string.ech_verdict_partial)
        else -> stringResource(R.string.ech_verdict_failed)
    }
    val detail = buildString {
        append(report.host)
        if (report.httpStatus > 0) {
            append(" · HTTP ${report.httpStatus}")
            if (report.httpElapsedMillis > 0L) append(" (${report.httpElapsedMillis} ms)")
        } else if (!report.error.isNullOrBlank()) {
            append(" · ${report.error}")
        }
        if (report.dnsMismatchDetected) {
            append("\n")
            append(stringResource(R.string.ech_dns_mismatch_badge))
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        shape = HanimeDefaults.Corners.medium,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun EchLogPanel(
    logs: List<EchLogEntry>,
    listState: LazyListState,
    timeFormat: SimpleDateFormat,
    onCopyLogs: () -> Unit,
    onClearLogs: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(HanimeDefaults.Spacing.extraSmall),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SettingsSectionTitle(
                        title = "${stringResource(R.string.ech_logs)}  ${logs.size}",
                    )
                }
                HapticTextButton(
                    onClick = onCopyLogs,
                    enabled = logs.isNotEmpty(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_select_all),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.ech_copy_logs),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                HapticTextButton(
                    onClick = onClearLogs,
                    enabled = logs.isNotEmpty(),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_clear_all),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.clear_logs),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }

        if (logs.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.ech_logs_empty),
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            itemsIndexed(
                items = logs,
                key = { index, entry -> "${entry.timestampMillis}-$index" },
            ) { _, entry ->
                EchLogRow(entry = entry, timeFormat = timeFormat)
            }
        }
    }
}

@Composable
private fun EchLogRow(
    entry: EchLogEntry,
    timeFormat: SimpleDateFormat,
) {
    val levelColor = when (entry.level) {
        EchLogLevel.Debug -> MaterialTheme.colorScheme.onSurfaceVariant
        EchLogLevel.Info -> MaterialTheme.colorScheme.primary
        EchLogLevel.Warning -> MaterialTheme.colorScheme.tertiary
        EchLogLevel.Error -> MaterialTheme.colorScheme.error
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = timeFormat.format(Date(entry.timestampMillis)),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = entry.level.name.uppercase(),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = levelColor,
            )
            Text(
                text = entry.tag,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SelectionContainer {
            Text(
                text = entry.message,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = if (entry.level == EchLogLevel.Error) levelColor else Color.Unspecified,
            )
        }
    }
}
