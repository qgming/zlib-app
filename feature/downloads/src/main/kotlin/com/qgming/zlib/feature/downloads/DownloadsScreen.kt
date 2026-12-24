package com.qgming.zlib.feature.downloads

import androidx.compose.ui.res.stringResource
import com.qgming.zlib.core.common.appText
import com.qgming.zlib.core.common.downloadSpeedText
import com.qgming.zlib.core.common.R as TextR

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.qgming.zlib.core.designsystem.ZlibCard
import com.qgming.zlib.core.designsystem.ZlibCardList
import com.qgming.zlib.core.designsystem.ZlibDownloadAction
import com.qgming.zlib.core.designsystem.ZlibDownloadActionButton
import com.qgming.zlib.core.designsystem.ZlibDownloadErrorBanner
import com.qgming.zlib.core.designsystem.ZlibDownloadHistoryButton
import com.qgming.zlib.core.designsystem.ZlibDownloadMetaTag
import com.qgming.zlib.core.designsystem.ZlibDownloadPhaseBanner
import com.qgming.zlib.core.designsystem.ZlibDownloadProgressBar
import com.qgming.zlib.core.designsystem.ZlibDownloadTone
import com.qgming.zlib.core.designsystem.ZlibGlassBottomSheet
import com.qgming.zlib.core.designsystem.ZlibLoading
import com.qgming.zlib.core.designsystem.ZlibMenuAction
import com.qgming.zlib.core.designsystem.ZlibPage
import com.qgming.zlib.core.designsystem.ZlibSectionActionButton
import com.qgming.zlib.core.designsystem.ZlibSectionTitle
import com.qgming.zlib.core.designsystem.ZlibStateCard
import com.qgming.zlib.core.designsystem.ZlibToastHost
import com.qgming.zlib.core.designsystem.launchLocalFile
import com.qgming.zlib.core.model.DownloadItem
import com.qgming.zlib.core.model.DownloadPhase
import com.qgming.zlib.core.model.DownloadState
import java.util.Locale
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenAccount: () -> Unit = {},
    onOpenDomains: () -> Unit = {},
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val feedbackGeneration by viewModel.feedbackGeneration.collectAsStateWithLifecycle()
    val notices = remember(viewModel, feedbackGeneration) {
        viewModel.events.filter { it.generation == feedbackGeneration && viewModel.canShowNotice(it) }
            .onEach(viewModel::consumeNotice).map { it.message }
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val loadedQueue = queue
    var failureId by remember { mutableStateOf<String?>(null) }
    val failure = loadedQueue?.firstOrNull { it.id == failureId && it.state == DownloadState.FAILED }
    val directoryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::setDirectory)
    }
    LifecycleStartEffect(viewModel) {
        viewModel.show()
        onStopOrDispose { viewModel.hide() }
    }
    LaunchedEffect(viewModel, lifecycleOwner, context, feedbackGeneration) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.fileIntents.collect { event ->
                if (viewModel.canLaunch(event)) {
                    launchLocalFile(context, event.file)?.let { viewModel.fileLaunchFailed(it, event.generation) }
                }
            }
        }
    }
    ZlibToastHost(notices, key = feedbackGeneration)
    val (records, tasks) = loadedQueue.orEmpty().partition { it.state == DownloadState.COMPLETED }

    ZlibPage(
        title = stringResource(TextR.string.text_download_manager),
        onBack = onBack,
        actions = { ZlibDownloadHistoryButton(onOpenHistory) },
    ) { padding ->
        ZlibCardList(padding) {
            if (loadedQueue == null) {
                item(key = "download-loading") { ZlibLoading() }
            } else if (loadedQueue.isEmpty()) {
                item(key = "download-empty") {
                    ZlibStateCard(
                        title = stringResource(TextR.string.text_no_download_tasks),
                        message = stringResource(TextR.string.text_tap_download_in_a_book_s_details_to_add_a_task_here),
                        cornerRadius = 24.dp,
                    )
                }
            }
            if (tasks.isNotEmpty()) {
                val hasRestartable = tasks.any { it.isRestartable() }
                item(key = "download-tasks") {
                    DownloadTasksHeader(
                        count = tasks.size,
                        showDownloadAll = hasRestartable,
                        onDownloadAll = viewModel::downloadAll,
                    )
                }
                items(tasks, key = { it.id }) { item -> DownloadRow(item, viewModel, onShowFailure = { failureId = item.id }) }
            }
            if (records.isNotEmpty()) {
                item(key = "download-records") {
                    DownloadCompletedHeader(
                        count = records.size,
                        topGap = tasks.isNotEmpty(),
                    )
                }
                items(records, key = { it.id }) { item -> DownloadRow(item, viewModel, onShowFailure = { failureId = item.id }) }
            }
        }
        ZlibGlassBottomSheet(
            show = failure != null,
            title = stringResource(TextR.string.text_download_incomplete),
            onDismiss = { failureId = null },
        ) {
            failure?.let { item ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val bookTitle = item.title.ifBlank { item.fileName }
                    if (bookTitle.isNotBlank()) {
                        Text(
                            text = bookTitle,
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = item.error.orEmpty().errorLabel(),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    when (item.error) {
                        "session", "quota" -> ZlibMenuAction(stringResource(TextR.string.text_manage_accounts_and_quota)) {
                            failureId = null; onOpenAccount()
                        }
                        "domain" -> ZlibMenuAction(stringResource(TextR.string.text_switch_domain)) {
                            failureId = null; onOpenDomains()
                        }
                        "storage", "storage_permission" -> ZlibMenuAction(stringResource(TextR.string.text_choose_download_folder_again)) {
                            failureId = null; directoryPicker.launch(null)
                        }
                    }
                    if (item.error != "unavailable") {
                        ZlibMenuAction(stringResource(TextR.string.text_retry_download)) {
                            failureId = null; viewModel.retry(item.id)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DownloadTasksHeader(
    showDownloadAll: Boolean,
    onDownloadAll: () -> Unit,
    count: Int? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionHeaderLabel(
            title = stringResource(TextR.string.text_download_tasks),
            count = count,
        )
        if (showDownloadAll) {
            ZlibSectionActionButton(
                text = stringResource(TextR.string.text_download_all),
                onClick = onDownloadAll,
            )
        }
    }
}

@Composable
private fun DownloadCompletedHeader(count: Int, topGap: Boolean) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (topGap) Spacer(Modifier.height(4.dp))
        SectionHeaderLabel(
            title = stringResource(TextR.string.text_completed),
            count = count,
        )
    }
}

@Composable
private fun SectionHeaderLabel(title: String, count: Int?) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZlibSectionTitle(title)
        if (count != null && count > 0) {
            Text(
                text = count.toString(),
                modifier = Modifier.padding(top = 4.dp),
                style = MiuixTheme.textStyles.footnote2.copy(fontFeatureSettings = "tnum"),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
    }
}

internal fun DownloadItem.isRestartable(): Boolean =
    (state == DownloadState.PAUSED || state == DownloadState.FAILED || state == DownloadState.CANCELLED) &&
        error != "unavailable"

@Composable
private fun DownloadRow(
    item: DownloadItem,
    viewModel: DownloadsViewModel,
    onShowFailure: () -> Unit,
) = DownloadTaskCard(
    item = item,
    onOpenCompleted = { viewModel.openCompleted(item.id) },
    onAction = { action ->
        when (action) {
            ZlibDownloadAction.Pause -> viewModel.pause(item.id)
            ZlibDownloadAction.Resume -> viewModel.resume(item.id)
            ZlibDownloadAction.Retry -> viewModel.retry(item.id)
            ZlibDownloadAction.Remove -> viewModel.remove(item.id)
        }
    },
    onShowFailure = onShowFailure,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadTaskCard(
    item: DownloadItem,
    onOpenCompleted: () -> Unit,
    onAction: (ZlibDownloadAction) -> Unit,
    onShowFailure: () -> Unit,
) {
    val progress = item.progress
    val formatTag = remember(item.extension, item.fileName) {
        item.extension.trim().ifBlank { item.fileName.substringAfterLast('.', "") }
            .trim()
            .takeIf { it.isNotEmpty() && it.length <= 8 }
            ?.uppercase(Locale.ROOT)
    }
    val primaryAction = when (item.state) {
        DownloadState.QUEUED, DownloadState.RESOLVING, DownloadState.DOWNLOADING -> ZlibDownloadAction.Pause
        DownloadState.PAUSED -> ZlibDownloadAction.Resume
        DownloadState.FAILED -> if (item.error == "unavailable") null else ZlibDownloadAction.Retry
        DownloadState.CANCELLED -> ZlibDownloadAction.Retry
        DownloadState.COMPLETED -> null
    }
    val completed = item.state == DownloadState.COMPLETED
    val phaseInfo = item.livePhase?.toBannerInfo()
        ?: if (item.state == DownloadState.RESOLVING) {
            PhaseBannerInfo(
                text = stringResource(TextR.string.text_download_resolving_link),
                tone = ZlibDownloadTone.Neutral,
            )
        } else {
            null
        }

    ZlibCard(
        cornerRadius = 24.dp,
        insideMargin = PaddingValues(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 14.dp),
        onClick = if (completed) onOpenCompleted else null,
    ) {
        // Tier 1: Title + optional metadata on left, pure-icon >=48dp actions on right.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = item.title.ifBlank { item.fileName },
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (completed) {
                    CompletedMetaRow(
                        formatTag = formatTag,
                        sizeBytes = item.totalBytes?.takeIf { it > 0 } ?: item.bytesWritten.takeIf { it > 0 },
                    )
                } else if (formatTag != null || item.authors.isNotBlank()) {
                    ActiveMetaRow(formatTag = formatTag, authors = item.authors)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (primaryAction != null) ZlibDownloadActionButton(primaryAction) { onAction(primaryAction) }
                ZlibDownloadActionButton(ZlibDownloadAction.Remove) { onAction(ZlibDownloadAction.Remove) }
            }
        }

        // Tier 2: Full-width status/resolving banner, progress bar, speed & error area.
        if (!completed) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (phaseInfo != null) {
                    ZlibDownloadPhaseBanner(
                        text = phaseInfo.text,
                        tone = phaseInfo.tone,
                    )
                }

                when (item.state) {
                    DownloadState.DOWNLOADING -> {
                        val speedLabel = stringResource(
                            TextR.string.text_downloading_with_speed,
                            downloadSpeedText(item.bytesPerSecond ?: 0L),
                        )
                        ZlibDownloadProgressBar(progress = progress, active = true)
                        StatusAndBytesRow(
                            status = speedLabel,
                            statusColor = MiuixTheme.colorScheme.primary,
                            statusWeight = FontWeight.Medium,
                            bytesText = formatProgressBytes(item.bytesWritten, item.totalBytes, progress),
                        )
                    }

                    DownloadState.FAILED -> {
                        val failureText = item.state.label() + item.error?.let { " · ${it.errorLabel()}" }.orEmpty()
                        ZlibDownloadErrorBanner(
                            text = failureText,
                            actionLabel = stringResource(TextR.string.text_view_details),
                            onAction = onShowFailure,
                        )
                        if (item.bytesWritten > 0L) {
                            SavedProgressBlock(
                                written = item.bytesWritten,
                                total = item.totalBytes,
                                progress = progress,
                            )
                        }
                    }

                    DownloadState.PAUSED, DownloadState.CANCELLED -> {
                        if (item.bytesWritten > 0L && progress != null) {
                            ZlibDownloadProgressBar(progress = progress, active = false)
                        }
                        val pausedStatus = item.state.label() +
                            if (item.state == DownloadState.PAUSED) {
                                item.error?.let { " · ${it.errorLabel()}" }.orEmpty()
                            } else {
                                ""
                            }
                        StatusAndBytesRow(
                            status = pausedStatus,
                            statusColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            statusWeight = FontWeight.Normal,
                            bytesText = if (item.bytesWritten > 0L) {
                                formatProgressBytes(item.bytesWritten, item.totalBytes, progress)
                            } else {
                                null
                            },
                        )
                    }

                    DownloadState.QUEUED, DownloadState.RESOLVING -> {
                        // When no live phase banner is displayed (e.g. waiting in queue behind another task),
                        // show the calm queue status line; when a phase banner is visible, preserve partial progress below it.
                        if (phaseInfo == null) {
                            StatusAndBytesRow(
                                status = item.state.label(),
                                statusColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                statusWeight = FontWeight.Normal,
                                bytesText = if (item.bytesWritten > 0L) {
                                    formatProgressBytes(item.bytesWritten, item.totalBytes, progress)
                                } else {
                                    null
                                },
                            )
                        } else if (item.bytesWritten > 0L) {
                            SavedProgressBlock(
                                written = item.bytesWritten,
                                total = item.totalBytes,
                                progress = progress,
                            )
                        }
                    }

                    DownloadState.COMPLETED -> Unit
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompletedMetaRow(formatTag: String?, sizeBytes: Long?) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(TextR.string.text_completed),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
        if (formatTag != null) {
            ZlibDownloadMetaTag(formatTag)
        }
        if (sizeBytes != null) {
            Text(
                text = sizeBytes.sizeText(),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ActiveMetaRow(formatTag: String?, authors: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (formatTag != null) {
            ZlibDownloadMetaTag(formatTag)
        }
        if (authors.isNotBlank()) {
            Text(
                text = authors,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SavedProgressBlock(written: Long, total: Long?, progress: Float?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (progress != null) {
            ZlibDownloadProgressBar(progress = progress, active = false)
        }
        formatProgressBytes(written, total, progress)?.let { bytes ->
            Text(
                text = bytes,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun StatusAndBytesRow(
    status: String,
    statusColor: androidx.compose.ui.graphics.Color,
    statusWeight: FontWeight,
    bytesText: String?,
) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Text(
                text = status,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = statusWeight,
                color = statusColor,
            )
            if (bytesText != null) {
                Text(
                    text = bytesText,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        },
    ) { measurables, constraints ->
        val maxWidth = constraints.maxWidth
        val horizontalGapPx = 12.dp.roundToPx()
        val verticalGapPx = 2.dp.roundToPx()
        if (measurables.size == 1) {
            val statusPlaceable = measurables[0].measure(constraints.copy(minWidth = maxWidth, maxWidth = maxWidth))
            layout(maxWidth, statusPlaceable.height) {
                statusPlaceable.placeRelative(0, 0)
            }
        } else {
            val bytesPlaceable = measurables[1].measure(constraints.copy(minWidth = 0))
            val statusIntrinsic = measurables[0].maxIntrinsicWidth(constraints.maxHeight)
            val fitsSingleRow = statusIntrinsic + horizontalGapPx + bytesPlaceable.width <= maxWidth
            if (fitsSingleRow) {
                val statusWidth = (maxWidth - bytesPlaceable.width - horizontalGapPx).coerceAtLeast(0)
                val statusPlaceable = measurables[0].measure(
                    constraints.copy(minWidth = statusWidth, maxWidth = statusWidth),
                )
                val height = maxOf(statusPlaceable.height, bytesPlaceable.height)
                layout(maxWidth, height) {
                    statusPlaceable.placeRelative(0, (height - statusPlaceable.height) / 2)
                    bytesPlaceable.placeRelative(
                        maxWidth - bytesPlaceable.width,
                        (height - bytesPlaceable.height) / 2,
                    )
                }
            } else {
                val statusPlaceable = measurables[0].measure(constraints.copy(minWidth = maxWidth, maxWidth = maxWidth))
                val height = statusPlaceable.height + verticalGapPx + bytesPlaceable.height
                layout(maxWidth, height) {
                    statusPlaceable.placeRelative(0, 0)
                    bytesPlaceable.placeRelative(0, statusPlaceable.height + verticalGapPx)
                }
            }
        }
    }
}

private data class PhaseBannerInfo(
    val text: String,
    val tone: ZlibDownloadTone,
)

@Composable
private fun DownloadPhase.toBannerInfo(): PhaseBannerInfo = when (this) {
    is DownloadPhase.Resolving -> {
        val activeHost = host?.takeIf { it.isNotBlank() }
        PhaseBannerInfo(
            text = if (activeHost == null) {
                stringResource(TextR.string.text_download_resolving_link)
            } else {
                stringResource(TextR.string.text_download_resolving_via_host, activeHost)
            },
            tone = ZlibDownloadTone.Neutral,
        )
    }
    is DownloadPhase.SwitchingSlowMirror -> PhaseBannerInfo(
        text = stringResource(TextR.string.text_download_switching_slow_mirror),
        tone = ZlibDownloadTone.Switching,
    )
    is DownloadPhase.SwitchingUnavailableMirror -> PhaseBannerInfo(
        text = stringResource(TextR.string.text_download_switching_unavailable_mirror),
        tone = ZlibDownloadTone.Switching,
    )
    is DownloadPhase.ResolvingAfterSwitch -> PhaseBannerInfo(
        text = stringResource(TextR.string.text_download_resolving_after_switch, host),
        tone = ZlibDownloadTone.Accent,
    )
    is DownloadPhase.Retrying -> PhaseBannerInfo(
        text = stringResource(TextR.string.text_download_retrying_in, delaySeconds, attempt, maxAttempts),
        tone = ZlibDownloadTone.Switching,
    )
    DownloadPhase.SwitchingAccount -> PhaseBannerInfo(
        text = stringResource(TextR.string.text_download_switching_account),
        tone = ZlibDownloadTone.Accent,
    )
    DownloadPhase.VerifyingSession -> PhaseBannerInfo(
        text = stringResource(TextR.string.text_download_verifying_session),
        tone = ZlibDownloadTone.Accent,
    )
}

private fun formatProgressBytes(written: Long, total: Long?, progress: Float?): String? = when {
    total != null && progress != null -> {
        val percent = (progress * 100f).toInt().coerceIn(0, 100)
        "$percent% · ${written.sizeText()} / ${total.sizeText()}"
    }
    written > 0L -> written.sizeText()
    else -> null
}

private fun DownloadState.label(): String = when (this) {
    DownloadState.QUEUED -> appText(TextR.string.text_queued)
    DownloadState.RESOLVING -> appText(TextR.string.text_resolving_url)
    DownloadState.DOWNLOADING -> appText(TextR.string.text_downloading)
    DownloadState.COMPLETED -> appText(TextR.string.text_completed)
    DownloadState.FAILED -> appText(TextR.string.text_failed)
    DownloadState.PAUSED -> appText(TextR.string.text_paused)
    DownloadState.CANCELLED -> appText(TextR.string.text_canceled)
}

private fun String.errorLabel(): String = when (this) {
    "quota" -> appText(TextR.string.text_daily_quota_exhausted)
    "session" -> appText(TextR.string.text_session_expired)
    "domain" -> appText(TextR.string.text_domain_blocked)
    "network" -> appText(TextR.string.text_network_error)
    "storage" -> appText(TextR.string.text_write_failed)
    "storage_permission" -> appText(TextR.string.text_download_folder_permission_expired_grant_access_again)
    "range" -> appText(TextR.string.text_invalid_resume_range_the_task_is_retained_please_retry)
    "invalid" -> appText(TextR.string.text_file_verification_failed_please_retry)
    "unavailable" -> appText(TextR.string.text_book_download_unavailable)
    "incomplete" -> appText(TextR.string.text_download_incomplete_progress_is_saved_retry_to_resume_2)
    "http_416" -> appText(TextR.string.text_resume_position_expired_retry_the_download)
    "http_404" -> appText(TextR.string.text_file_not_found)
    "foreground_unavailable" -> appText(TextR.string.text_download_foreground_unavailable)
    "foreground_timeout" -> appText(TextR.string.text_download_foreground_timeout)
    else -> appText(TextR.string.text_please_retry)
}

private fun Long.sizeText(): String = when {
    this >= 1024L * 1024L -> "%.1f MB".format(this / 1024.0 / 1024.0)
    this >= 1024L -> "%.0f KB".format(this / 1024.0)
    else -> "$this B"
}
