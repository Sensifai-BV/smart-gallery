package com.smartgallery.app.ui.photos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartgallery.app.R
import com.smartgallery.app.ui.photos.components.GallerySearchBar
import com.smartgallery.app.ui.photos.components.PhotoThumbnailItem
import com.smartgallery.app.ui.photos.components.ProcessingBanner
import com.smartgallery.app.ui.util.DateHeaders
import com.smartgallery.app.ui.util.GalleryRow

@Composable
fun PhotosGridScreen(
    onOpenPhoto: (Long) -> Unit,
    contentPadding: PaddingValues,
    viewModel: PhotosViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gridState = rememberLazyGridState()
    val context = LocalContext.current
    val columns = 3

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
    ) {
        GallerySearchBar(
            query = state.query,
            onQueryChange = viewModel::onQueryChange,
            onSearch = viewModel::onSearch,
            active = state.searchActive && state.unlocked,
            onActiveChange = { active ->
                if (state.unlocked) viewModel.onActiveChange(active)
            },
            recents = state.recents,
            suggestions = state.suggestions,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
        ProcessingBanner(
            progress = state.progress,
            visible = state.bannerVisible,
            onDismiss = viewModel::dismissBanner
        )
        if (state.empty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp)
                ) {
                    Text(
                        text = if (state.isSearching) {
                            stringResource(R.string.search_no_results, state.query)
                        } else {
                            stringResource(R.string.empty_library_title)
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = if (state.isSearching) {
                            stringResource(R.string.search_no_results_hint)
                        } else {
                            stringResource(R.string.empty_library_body)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        } else {
            val rows = state.rows
            val spanLookup = remember(rows) {
                derivedStateOf { rows }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                contentPadding = PaddingValues(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    items = spanLookup.value,
                    key = { it.key },
                    span = { row ->
                        if (row is GalleryRow.Header) GridItemSpan(columns) else GridItemSpan(1)
                    }
                ) { row ->
                    when (row) {
                        is GalleryRow.Header -> {
                            Text(
                                text = DateHeaders.label(context, row.epochMs),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                            )
                        }
                        is GalleryRow.Photo -> {
                            PhotoThumbnailItem(
                                item = row.item,
                                onClick = { onOpenPhoto(row.item.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}
