package com.smartgallery.app.ui.photos.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.smartgallery.app.R
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors

@Immutable
data class SearchSuggestion(val text: String)

@Composable
fun GallerySearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    active: Boolean,
    onActiveChange: (Boolean) -> Unit,
    recents: List<String>,
    suggestions: List<SearchSuggestion>,
    modifier: Modifier = Modifier
) {
    val colors = LocalGalleryColors.current
    val focusManager = LocalFocusManager.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.secondaryGrouped)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = stringResource(R.string.content_desc_search),
                    tint = colors.labelSecondary,
                    modifier = Modifier.size(18.dp)
                )

                Spacer(modifier = Modifier.width(6.dp))

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_placeholder),
                            style = GalleryTypography.Callout,
                            color = colors.labelSecondary,
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = GalleryTypography.Callout.copy(color = colors.labelPrimary),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                onSearch(query)
                                onActiveChange(false)
                                focusManager.clearFocus()
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused && !active) {
                                    onActiveChange(true)
                                }
                            }
                    )
                }

                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clickable {
                                onQueryChange("")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Cancel,
                            contentDescription = stringResource(R.string.content_desc_clear),
                            tint = colors.labelTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = active || query.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                TextButton(
                    onClick = {
                        onActiveChange(false)
                        onQueryChange("")
                        onSearch("")
                        focusManager.clearFocus()
                    },
                    modifier = Modifier
                        .height(38.dp)
                        .padding(start = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = GalleryTypography.Body,
                        color = colors.accent
                    )
                }
            }
        }

        if (active && (recents.isNotEmpty() || suggestions.isNotEmpty())) {
            val separator = colors.separator
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceCard)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
            ) {
                if (recents.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.search_recent),
                        style = GalleryTypography.FootnoteMedium,
                        color = colors.labelSecondary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                    )
                    recents.forEachIndexed { index, recent ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .drawBehind {
                                    if (index < recents.size - 1 || suggestions.isNotEmpty()) {
                                        drawLine(
                                            color = separator,
                                            start = Offset(44.dp.toPx(), size.height),
                                            end = Offset(size.width, size.height),
                                            strokeWidth = 0.5.dp.toPx()
                                        )
                                    }
                                }
                                .clickable {
                                    onQueryChange(recent)
                                    onSearch(recent)
                                    onActiveChange(false)
                                    focusManager.clearFocus()
                                }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = colors.labelTertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = recent,
                                style = GalleryTypography.Body,
                                color = colors.labelPrimary
                            )
                        }
                    }
                }

                if (suggestions.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.search_suggestions),
                        style = GalleryTypography.FootnoteMedium,
                        color = colors.labelSecondary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                    )
                    suggestions.forEachIndexed { index, suggestion ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .drawBehind {
                                    if (index < suggestions.size - 1) {
                                        drawLine(
                                            color = separator,
                                            start = Offset(44.dp.toPx(), size.height),
                                            end = Offset(size.width, size.height),
                                            strokeWidth = 0.5.dp.toPx()
                                        )
                                    }
                                }
                                .clickable {
                                    onQueryChange(suggestion.text)
                                    onSearch(suggestion.text)
                                    onActiveChange(false)
                                    focusManager.clearFocus()
                                }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = colors.labelTertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = suggestion.text,
                                style = GalleryTypography.Body,
                                color = colors.labelPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
