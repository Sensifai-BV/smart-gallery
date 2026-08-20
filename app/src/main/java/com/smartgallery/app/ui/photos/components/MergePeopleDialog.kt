package com.smartgallery.app.ui.photos.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.smartgallery.app.R

@Composable
fun MergePeopleDialog(
    name: String,
    onMerge: () -> Unit,
    onKeepSeparate: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.merge_people_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Text(
                text = stringResource(R.string.merge_people_body, name),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(onClick = onMerge) {
                Text(stringResource(R.string.merge_people_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepSeparate) {
                Text(stringResource(R.string.merge_people_keep_separate))
            }
        }
    )
}
