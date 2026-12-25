package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.DownloadFormatUtils
import com.example.data.remote.DownloadQueueItem
import com.example.data.remote.DownloadQueueStatus
import com.example.data.remote.DownloadSplitMode
import com.example.media.VideoMetadataHelper
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberBg

@Composable
fun ThumbnailWithDuration(
    coverUrl: String,
    durationSec: Int,
    contentDescription: String?,
    widthDp: Int = 88,
    heightDp: Int = 56,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .width(widthDp.dp)
            .height(heightDp.dp),
    ) {
        AsyncThumbImage(
            url = coverUrl,
            contentDescription = contentDescription,
            cornerRadius = 10.dp,
            modifier = Modifier
                .width(widthDp.dp)
                .height(heightDp.dp),
        )
        if (durationSec > 0) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.Black.copy(alpha = 0.78f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp),
            ) {
                Text(
                    text = VideoMetadataHelper.formatDuration(durationSec * 1000L),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

@Composable
fun DownloadQueueCard(
    item: DownloadQueueItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusBadge = when (item.status) {
        DownloadQueueStatus.STARTING -> Triple("Starting", EmberSoft, EmberRed)
        DownloadQueueStatus.DOWNLOADING -> Triple("${item.progressPct}%", EmberSoft, EmberRed)
        DownloadQueueStatus.SPLITTING -> Triple("Splitting", WarningAmberBg, WarningAmber)
        DownloadQueueStatus.PAUSED -> Triple("Paused", WarningAmberBg, WarningAmber)
        DownloadQueueStatus.COMPLETED -> Triple("Saved", SuccessGreenBg, SuccessGreen)
        DownloadQueueStatus.CANCELLED -> Triple("Cancelled", CardSurfaceElevated, TextSecondary)
        DownloadQueueStatus.FAILED -> Triple("Failed", EmberSoft, EmberRed)
    }

    val modeLabel = when (item.splitMode) {
        DownloadSplitMode.BY_EPISODE -> "By episode"
        DownloadSplitMode.EVERY_N_MINUTES -> "Every ${item.splitMinutes} min"
        DownloadSplitMode.CUSTOM_RANGE -> {
            val startTxt = VideoMetadataHelper.formatDuration(item.customStartSec * 1000L)
            val endTxt = if (item.customEndSec > 0) {
                VideoMetadataHelper.formatDuration(item.customEndSec * 1000L)
            } else {
                "End"
            }
            "$startTxt – $endTxt"
        }
    }

    val sizeLine = buildString {
        if (item.totalBytes > 0L) {
            append("${DownloadFormatUtils.formatMb(item.downloadedBytes)} / ${DownloadFormatUtils.formatMb(item.totalBytes)}")
        } else if (item.downloadedBytes > 0L) {
            append(DownloadFormatUtils.formatMb(item.downloadedBytes))
        }
        val speedTxt = DownloadFormatUtils.formatSpeed(item.speedBytesPerSec)
        val etaTxt = DownloadFormatUtils.formatEta(item.etaSeconds)
        if (speedTxt.isNotEmpty() && item.isActive) {
            if (isNotEmpty()) append(" • ")
            append(speedTxt)
        }
        if (etaTxt.isNotEmpty() && item.isActive) {
            if (isNotEmpty()) append(" • ")
            append("~$etaTxt")
        }
    }

    val borderColor = when (item.status) {
        DownloadQueueStatus.COMPLETED -> SuccessGreenBorder
        DownloadQueueStatus.DOWNLOADING,
        DownloadQueueStatus.STARTING,
        DownloadQueueStatus.SPLITTING -> EmberRed.copy(alpha = 0.55f)
        DownloadQueueStatus.PAUSED -> WarningAmber.copy(alpha = 0.45f)
        DownloadQueueStatus.FAILED -> EmberRed.copy(alpha = 0.45f)
        DownloadQueueStatus.CANCELLED -> SubtleBorder
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("download_queue_card_${item.status.name.lowercase()}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ThumbnailWithDuration(
                    coverUrl = item.info.coverUrl,
                    durationSec = item.page.durationSec.takeIf { it > 0 } ?: item.info.durationSec,
                    contentDescription = item.info.title,
                    widthDp = 82,
                    heightDp = 52,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = if (item.info.pages.size > 1) {
                            "P${item.page.pageNumber} • ${item.page.title}"
                        } else {
                            item.info.title
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${item.info.platformLabel} • $modeLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = statusBadge.second,
                        ) {
                            Text(
                                text = statusBadge.first,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = statusBadge.third,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (item.status == DownloadQueueStatus.COMPLETED) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Completed",
                                tint = SuccessGreen,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = item.statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = SuccessGreen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else if (item.status == DownloadQueueStatus.FAILED) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Failed",
                                tint = EmberRed,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = item.errorMessage ?: item.statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = EmberRed,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else if (sizeLine.isNotEmpty()) {
                        Text(
                            text = "${item.progressPct}% • $sizeLine",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (item.statusText.isNotBlank()) {
                        Text(
                            text = item.statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (item.isActive || item.status == DownloadQueueStatus.PAUSED) {
                LinearProgressIndicator(
                    progress = { (item.progressPct / 100f).coerceIn(0f, 1f) },
                    color = if (item.status == DownloadQueueStatus.PAUSED) WarningAmber else EmberRed,
                    trackColor = CardSurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    item.isActive -> {
                        OutlinedButton(
                            onClick = onPause,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = WarningAmber),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("download_pause_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = "Pause download",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Pause")
                        }
                        OutlinedButton(
                            onClick = onCancel,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("download_cancel_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel download",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    }

                    item.status == DownloadQueueStatus.PAUSED ||
                        item.status == DownloadQueueStatus.CANCELLED ||
                        item.status == DownloadQueueStatus.FAILED -> {
                        val isResumeLabel = item.canResume || item.status == DownloadQueueStatus.PAUSED
                        OutlinedButton(
                            onClick = onResume,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, EmberRed),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = EmberRed),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("download_resume_button"),
                        ) {
                            Icon(
                                imageVector = if (isResumeLabel) Icons.Rounded.PlayArrow else Icons.Rounded.Refresh,
                                contentDescription = if (isResumeLabel) "Resume download" else "Retry download",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isResumeLabel) "Resume" else "Retry")
                        }
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("download_dismiss_button"),
                        ) {
                            Text("Dismiss")
                        }
                    }

                    item.status == DownloadQueueStatus.COMPLETED -> {
                        OutlinedButton(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("download_dismiss_button"),
                        ) {
                            Text("Dismiss")
                        }
                    }
                }
            }
        }
    }
}
