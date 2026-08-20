package com.smartgallery.app.ui.photos.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartgallery.app.R
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors

@Composable
fun MergePeopleDialog(
    name: String,
    onMerge: () -> Unit,
    onKeepSeparate: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalGalleryColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(14.dp),
        containerColor = colors.surfaceCard,
        modifier = Modifier
            .widthIn(max = 400.dp)
            .padding(horizontal = 20.dp)
            .imePadding(),
        title = {
            Text(
                text = stringResource(R.string.merge_people_title),
                style = GalleryTypography.Headline,
                color = colors.labelPrimary
            )
        },
        text = {
            Text(
                text = stringResource(R.string.merge_people_body, name),
                style = GalleryTypography.Subhead,
                color = colors.labelSecondary
            )
        },
        confirmButton = {
            TextButton(
                onClick = onMerge,
                modifier = Modifier.heightIn(min = 44.dp)
            ) {
                Text(
                    text = stringResource(R.string.merge_people_confirm),
                    style = GalleryTypography.Headline,
                    color = colors.accent
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onKeepSeparate,
                modifier = Modifier.heightIn(min = 44.dp)
            ) {
                Text(
                    text = stringResource(R.string.merge_people_keep_separate),
                    style = GalleryTypography.Body,
                    color = colors.labelSecondary
                )
            }
        }
    )
}
