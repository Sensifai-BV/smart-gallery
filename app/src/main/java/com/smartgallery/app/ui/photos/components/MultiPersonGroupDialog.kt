package com.smartgallery.app.ui.photos.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartgallery.app.R
import com.smartgallery.app.core.model.DetectedFace

data class GroupOption(
    val id: String,
    val titleRes: Int
)

val GROUP_OPTIONS = listOf(
    GroupOption("family", R.string.group_family),
    GroupOption("friends", R.string.group_friends),
    GroupOption("family_and_friends", R.string.group_family_and_friends),
    GroupOption("colleagues", R.string.group_colleagues),
    GroupOption("classmates", R.string.group_classmates),
    GroupOption("couple", R.string.group_couple),
    GroupOption("team", R.string.group_team),
    GroupOption("other", R.string.group_other)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiPersonGroupDialog(
    faces: List<DetectedFace>,
    initialLabel: String? = null,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedOptionId by remember { mutableStateOf<String?>(null) }
    var customText by remember { mutableStateOf(initialLabel ?: "") }

    val namedList = faces.mapNotNull { it.displayName?.takeIf { name -> name.isNotBlank() } }.distinct()
    val unnamedCount = faces.size - namedList.size
    val subtitle = buildString {
        if (namedList.isNotEmpty()) {
            append(namedList.joinToString(", "))
            if (unnamedCount > 0) {
                append(", +$unnamedCount")
            }
        } else {
            append("${faces.size} ")
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.who_are_these_people),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (subtitle.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.who_are_these_people_body, subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GROUP_OPTIONS.forEach { option ->
                        val optionText = stringResource(option.titleRes)
                        val isSelected = selectedOptionId == option.id || customText.equals(optionText, ignoreCase = true)
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                if (isSelected) {
                                    selectedOptionId = null
                                    customText = ""
                                } else {
                                    selectedOptionId = option.id
                                    customText = optionText
                                }
                            },
                            label = { Text(optionText) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = customText,
                    onValueChange = {
                        customText = it
                        selectedOptionId = null
                    },
                    label = { Text(stringResource(R.string.group_custom_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val finalChoice = customText.trim().ifBlank {
                        selectedOptionId?.let { optId ->
                            GROUP_OPTIONS.find { it.id == optId }?.let { opt ->
                                context.getString(opt.titleRes)
                            }
                        } ?: ""
                    }
                    if (finalChoice.isNotBlank()) {
                        onConfirm(finalChoice)
                    } else {
                        onDismiss()
                    }
                },
                enabled = customText.isNotBlank() || selectedOptionId != null
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.skip_for_now))
            }
        }
    )
}
