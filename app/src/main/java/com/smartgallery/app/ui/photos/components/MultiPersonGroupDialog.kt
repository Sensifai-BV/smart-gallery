package com.smartgallery.app.ui.photos.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartgallery.app.R
import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors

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
    GroupOption("team", R.string.group_team)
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
    val colors = LocalGalleryColors.current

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

    val context = LocalContext.current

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
                text = stringResource(R.string.who_are_these_people),
                style = GalleryTypography.Headline,
                color = colors.labelPrimary
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (subtitle.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.who_are_these_people_body, subtitle),
                        style = GalleryTypography.Footnote,
                        color = colors.labelSecondary,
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) colors.accent else colors.secondaryGrouped)
                                .clickable {
                                    if (isSelected) {
                                        selectedOptionId = null
                                        customText = ""
                                    } else {
                                        selectedOptionId = option.id
                                        customText = optionText
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = optionText,
                                style = GalleryTypography.Subhead,
                                color = if (isSelected) Color.White else colors.labelPrimary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.secondaryGrouped)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (customText.isEmpty()) {
                            Text(
                                text = stringResource(R.string.group_custom_hint),
                                style = GalleryTypography.Subhead,
                                color = colors.labelTertiary
                            )
                        }
                        BasicTextField(
                            value = customText,
                            onValueChange = {
                                customText = it
                                selectedOptionId = null
                            },
                            singleLine = true,
                            textStyle = GalleryTypography.Subhead.copy(color = colors.labelPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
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
                enabled = customText.isNotBlank() || selectedOptionId != null,
                modifier = Modifier.heightIn(min = 44.dp)
            ) {
                Text(
                    text = stringResource(R.string.save),
                    style = GalleryTypography.Headline,
                    color = colors.accent
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 44.dp)
            ) {
                Text(
                    text = stringResource(R.string.skip_for_now),
                    style = GalleryTypography.Body,
                    color = colors.labelSecondary
                )
            }
        }
    )
}
