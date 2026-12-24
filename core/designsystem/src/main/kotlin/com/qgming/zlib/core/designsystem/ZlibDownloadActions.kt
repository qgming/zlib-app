package com.qgming.zlib.core.designsystem

import com.qgming.zlib.core.common.appText
import com.qgming.zlib.core.common.R as TextR

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class ZlibDownloadAction(private val labelRes: Int, private val iconProvider: () -> ImageVector) {
    Pause(TextR.string.text_pause_download, { ZlibIcons.Pause }),
    Resume(TextR.string.text_resume_download, { ZlibIcons.Play }),
    Retry(TextR.string.text_retry_download, { ZlibIcons.Refresh }),
    Remove(TextR.string.text_remove_task_record, { ZlibIcons.Close });

    val label: String get() = appText(labelRes)
    internal val icon: ImageVector get() = iconProvider()
}

enum class ZlibDownloadTone {
    Neutral,
    Accent,
    Switching,
    Error,
}

@Composable
fun ZlibDownloadActionButton(action: ZlibDownloadAction, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val tint = when (action) {
        ZlibDownloadAction.Resume, ZlibDownloadAction.Retry -> colors.primary
        ZlibDownloadAction.Pause -> colors.onSurface
        ZlibDownloadAction.Remove -> colors.onSurfaceVariantSummary
    }
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp), backgroundColor = Color.Transparent) {
        Icon(action.icon, action.label, modifier = Modifier.size(22.dp), tint = tint)
    }
}

@Composable
fun ZlibDownloadPhaseBanner(
    text: String,
    tone: ZlibDownloadTone,
    modifier: Modifier = Modifier,
) {
    val (container, content) = toneColors(tone)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(container)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InfiniteProgressIndicator(
            modifier = Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
            color = content,
            size = 16.dp,
            strokeWidth = 1.8.dp,
            orbitingDotSize = 2.8.dp,
        )
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = FontWeight.Medium,
            color = content,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZlibDownloadErrorBanner(
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (container, content) = toneColors(ZlibDownloadTone.Error)
    val actionBackground = content.copy(alpha = if (zlibIsDark()) 0.20f else 0.12f)
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(container)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(end = 8.dp),
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = FontWeight.Medium,
            color = content,
        )
        Text(
            text = actionLabel,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(actionBackground)
                .clickable(role = Role.Button, onClick = onAction)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            style = MiuixTheme.textStyles.footnote2,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
        )
    }
}

@Composable
fun ZlibDownloadProgressBar(
    progress: Float?,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val dark = zlibIsDark()
    val trackColor = colors.onSurface.copy(alpha = if (dark) 0.12f else 0.08f)
    val barColors = if (active) {
        ProgressIndicatorDefaults.progressIndicatorColors(
            foregroundColor = colors.primary,
            backgroundColor = trackColor,
        )
    } else {
        ProgressIndicatorDefaults.progressIndicatorColors(
            foregroundColor = colors.onSurfaceVariantSummary.copy(alpha = 0.55f),
            backgroundColor = trackColor,
        )
    }
    LinearProgressIndicator(
        progress = progress,
        modifier = modifier.fillMaxWidth(),
        colors = barColors,
        height = 5.dp,
    )
}

@Composable
fun ZlibDownloadMetaTag(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val dark = zlibIsDark()
    Text(
        text = text,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.onSurface.copy(alpha = if (dark) 0.10f else 0.06f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MiuixTheme.textStyles.footnote2,
        fontWeight = FontWeight.SemiBold,
        color = colors.onSurfaceVariantSummary,
        maxLines = 1,
    )
}

@Composable
private fun toneColors(tone: ZlibDownloadTone): Pair<Color, Color> {
    val colors = MiuixTheme.colorScheme
    val dark = zlibIsDark()
    return when (tone) {
        ZlibDownloadTone.Neutral ->
            colors.onSurface.copy(alpha = if (dark) 0.08f else 0.05f) to colors.onSurfaceVariantSummary
        ZlibDownloadTone.Accent ->
            colors.primary.copy(alpha = if (dark) 0.16f else 0.09f) to colors.primary
        ZlibDownloadTone.Switching ->
            if (dark) {
                Color(0xFFFBBF24).copy(alpha = 0.15f) to Color(0xFFFCD34D)
            } else {
                Color(0xFFD97706).copy(alpha = 0.10f) to Color(0xFFB45309)
            }
        ZlibDownloadTone.Error ->
            colors.error.copy(alpha = if (dark) 0.16f else 0.08f) to colors.error
    }
}
