package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ProjectEntity
import com.example.data.local.StepStatus
import com.example.media.VideoMetadataHelper
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.StatusPill
import com.example.ui.components.SuccessStatusPill
import com.example.ui.components.TopStudioBar
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    projects: List<ProjectEntity>,
    segmentCounts: Map<Long, Int>,
    activeTaskLabels: Map<Long, String> = emptyMap(),
    onBack: () -> Unit,
    onCreateNew: () -> Unit,
    onOpenProject: (Long) -> Unit,
    onDeleteProject: (ProjectEntity) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<ProjectEntity?>(null) }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("မှတ်တမ်း", "History"),
                onBack = onBack,
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateNew,
                containerColor = EmberRed,
                contentColor = TextPrimary,
                shape = CircleShape,
                modifier = Modifier.testTag("history_new_fab"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create Dubbing")
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (projects.isEmpty()) {
                    item {
                        DarkStudioCard {
                            Text(
                                text = tr("ပရောဂျက် မရှိသေးပါ", "No projects yet"),
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tr(
                                    "ဗီဒီယို အသစ်တင်ပြီး ပထမဆုံး Recap ပရောဂျက်ကို စတင်လိုက်ပါ။",
                                    "Import a video to start your first recap project.",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(16.dp))
                            EmberGradientButton(
                                text = tr("Dubbing အသစ်ဖန်တီးရန်", "Create New Dubbing"),
                                icon = Icons.Rounded.Add,
                                onClick = onCreateNew,
                            )
                        }
                    }
                } else {
                    items(projects, key = { it.id }) { proj ->
                        HistoryProjectCard(
                            project = proj,
                            segmentCount = segmentCounts[proj.id] ?: 0,
                            activeTaskLabel = activeTaskLabels[proj.id],
                            onClick = { onOpenProject(proj.id) },
                            onDeleteClick = { pendingDelete = proj },
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { proj ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = CardSurfaceElevated,
            title = { Text(tr("ပရောဂျက် ဖျက်မလား?", "Delete project?"), color = TextPrimary) },
            text = {
                Text(
                    tr(
                        "\"${proj.name}\" နှင့် စက်ထဲက ဖိုင်များကို ဖျက်ပစ်မလား?",
                        "Delete \"${proj.name}\" and its local files?",
                    ),
                    color = TextSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteProject(proj)
                        pendingDelete = null
                    }
                ) {
                    Text(tr("ဖျက်မည်", "Delete"), color = EmberRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(tr("ပယ်ဖျက်", "Cancel"), color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun HistoryProjectCard(
    project: ProjectEntity,
    segmentCount: Int,
    activeTaskLabel: String?,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val thumbBitmap = remember(project.thumbnailPath) {
        if (project.thumbnailPath.isNotBlank() && File(project.thumbnailPath).exists()) {
            BitmapFactory.decodeFile(project.thumbnailPath)
        } else null
    }
    val dateLabel = remember(project.updatedAt) {
        SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(project.updatedAt))
    }
    val completedSteps = listOf(
        project.step1Status,
        project.step2Status,
        project.step3Status,
        project.step4Status,
        project.step5Status,
    ).count { it == StepStatus.COMPLETED.name }

    DarkStudioCard(
        onClick = onClick,
        modifier = Modifier.testTag("history_card_${project.id}"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap.asImageBitmap(),
                    contentDescription = project.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MovieCreation,
                    contentDescription = null,
                    tint = TextMuted,
                    modifier = Modifier.size(36.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(EmberRed),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(28.dp),
                )
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.78f),
            ) {
                Text(
                    text = VideoMetadataHelper.formatDuration(project.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${VideoMetadataHelper.formatDuration(project.durationMs)} • $dateLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    if (activeTaskLabel != null) {
                        StatusPill(
                            text = activeTaskLabel,
                            color = WarningAmber,
                            backgroundColor = EmberSoft,
                            borderColor = EmberRed.copy(alpha = 0.65f),
                        )
                    } else if (completedSteps == 5) {
                        SuccessStatusPill(tr("ထုတ်ပြီး", "Exported"))
                    } else {
                        StatusPill(
                            text = tr("အဆင့် $completedSteps/5", "Step $completedSteps/5"),
                            color = WarningAmber,
                            backgroundColor = EmberSoft,
                            borderColor = EmberRed.copy(alpha = 0.4f),
                        )
                    }
                    if (segmentCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = CardSurfaceElevated,
                            border = BorderStroke(1.dp, SubtleBorder),
                        ) {
                            Text(
                                text = tr("$segmentCount ကြောင်း", "$segmentCount lines"),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.testTag("history_delete_${project.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete project",
                    tint = TextMuted,
                )
            }
        }
    }
}
