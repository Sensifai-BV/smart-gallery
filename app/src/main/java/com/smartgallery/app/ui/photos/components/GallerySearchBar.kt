package com.smartgallery.app.ui.photos.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DockedSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartgallery.app.R

@Immutable
data class SearchSuggestion(val text: String)

@OptIn(ExperimentalMaterial3Api::class)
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
    DockedSearchBar(
        modifier = modifier.fillMaxWidth(),
        inputField = {
            SearchBarDefaults.InputField(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = {
                    onSearch(it)
                    onActiveChange(false)
                },
                expanded = active,
                onExpandedChange = onActiveChange,
                placeholder = { Text(stringResource(R.string.search_placeholder)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = stringResource(R.string.content_desc_search)
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.content_desc_clear)
                            )
                        }
                    }
                }
            )
        },
        expanded = active,
        onExpandedChange = onActiveChange
    ) {
        Column(modifier = Modifier.padding(bottom = 8.dp)) {
            if (recents.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.search_recent),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                recents.forEach { recent ->
                    ListItem(
                        headlineContent = { Text(recent) },
                        leadingContent = {
                            Icon(Icons.Outlined.Search, contentDescription = null)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onQueryChange(recent)
                                onSearch(recent)
                                onActiveChange(false)
                            }
                    )
                }
            }
            if (suggestions.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.search_suggestions),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                suggestions.forEach { suggestion ->
                    ListItem(
                        headlineContent = { Text(suggestion.text) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onQueryChange(suggestion.text)
                                onSearch(suggestion.text)
                                onActiveChange(false)
                            }
                    )
                }
            }
        }
    }
}
