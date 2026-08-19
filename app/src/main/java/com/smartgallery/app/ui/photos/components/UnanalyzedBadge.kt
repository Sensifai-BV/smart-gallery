package com.smartgallery.app.ui.photos.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartgallery.app.R
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.ui.theme.BadgeScrim

@Immutable
data class BadgeVisual(val labelRes: Int)

@Composable
fun UnanalyzedBadge(
    status: ProcessingStatus,
    modifier: Modifier = Modifier
) {
    val visual = when (status) {
        ProcessingStatus.PENDING -> BadgeVisual(R.string.unanalyzed_badge)
        ProcessingStatus.ANALYZING -> BadgeVisual(R.string.processing_badge)
        ProcessingStatus.FAILED -> BadgeVisual(R.string.failed_badge)
        ProcessingStatus.INDEXED -> null
    }
    AnimatedVisibility(
        visible = visual != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        if (visual != null) {
            Box(
                modifier = Modifier
                    .background(BadgeScrim, RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(visual.labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    }
}
