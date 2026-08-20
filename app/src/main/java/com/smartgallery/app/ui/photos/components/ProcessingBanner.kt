package com.smartgallery.app.ui.photos.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartgallery.app.R
import com.smartgallery.app.core.model.IndexingProgress
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors

@Composable
fun ProcessingBanner(
    progress: IndexingProgress,
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalGalleryColors.current
    AnimatedVisibility(
        visible = visible && (progress.isRunning || progress.pending > 0),
        enter = expandVertically(),
        exit = shrinkVertically(),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.secondaryGrouped)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colors.accent
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        val statusText = when {
                            progress.isPausedThermal -> stringResource(R.string.indexing_paused_thermal)
                            progress.isPausedBattery -> stringResource(R.string.indexing_paused_battery)
                            progress.isPausedStorage -> stringResource(R.string.indexing_paused_storage)
                            else -> stringResource(
                                R.string.indexing_progress,
                                progress.processed,
                                progress.total,
                                progress.percent
                            )
                        }
                        Text(
                            text = statusText,
                            style = GalleryTypography.FootnoteMedium,
                            color = colors.labelPrimary
                        )
                        if (progress.unlocked && progress.remaining > 0) {
                            Text(
                                text = stringResource(R.string.indexing_unlock_ready),
                                style = GalleryTypography.Caption1,
                                color = colors.labelSecondary,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.dismiss),
                            tint = colors.labelSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { progress.percent / 100f },
                    color = colors.accent,
                    trackColor = colors.tertiaryGrouped,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }
        }
    }
}
