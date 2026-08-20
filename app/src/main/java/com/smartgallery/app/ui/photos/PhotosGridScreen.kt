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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.smartgallery.app.R
import com.smartgallery.app.ui.photos.components.GallerySearchBar
import com.smartgallery.app.ui.photos.components.MergePeopleDialog
import com.smartgallery.app.ui.photos.components.PhotoThumbnailItem
import com.smartgallery.app.ui.photos.components.ProcessingBanner
import com.smartgallery.app.ui.photos.components.WhoIsThisPersonCard
import com.smartgallery.app.ui.util.DateHeaders

@Composable
fun PhotosGridScreen(
    onOpenPhoto: (Long) -> Unit,
    contentPadding: PaddingValues,
    viewModel: PhotosViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val progress by viewModel.indexingProgress.collectAsStateWithLifecycle()
    val unnamedCluster by viewModel.unnamedCluster.collectAsStateWithLifecycle()
    val pagedItems = viewModel.pagedMedia.collectAsLazyPagingItems()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle(initialValue = emptyList())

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
            active = state.searchActive,
            onActiveChange = viewModel::onActiveChange,
            recents = state.recents,
            suggestions = state.suggestions,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )

        ProcessingBanner(
            progress = progress,
            visible = state.bannerVisible,
            onDismiss = viewModel::dismissBanner
        )

        if (!state.isSearching && unnamedCluster != null) {
            WhoIsThisPersonCard(
                cluster = unnamedCluster!!,
                onSaveName = { name -> viewModel.savePersonName(unnamedCluster!!.id, name) },
                onSkip = { viewModel.skipPerson(unnamedCluster!!.id) },
                onNotAPerson = { viewModel.dismissPerson(unnamedCluster!!.id) }
            )
        }

        if (state.isSearching) {
            if (searchResults.isEmpty()) {
                SearchEmptyState(query = state.query)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(searchResults.size, key = { searchResults[it].id }) { index ->
                        PhotoThumbnailItem(
                            item = searchResults[index],
                            onClick = { onOpenPhoto(searchResults[index].id) }
                        )
                    }
                }
            }
        } else {
            if (pagedItems.itemCount == 0 && !progress.isRunning) {
                EmptyLibraryState()
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    contentPadding = PaddingValues(2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(
                        count = pagedItems.itemCount,
                        key = { index ->
                            when (val item = pagedItems[index]) {
                                is PagingItem.Header -> "header-${item.epochMs}"
                                is PagingItem.Photo -> "photo-${item.item.id}"
                                null -> "placeholder-$index"
                            }
                        },
                        span = { index ->
                            val span = if (pagedItems[index] is PagingItem.Header) columns else 1
                            GridItemSpan(span)
                        },
                        contentType = { index ->
                            if (pagedItems[index] is PagingItem.Header) "header" else "photo"
                        }
                    ) { index ->
                        val item = pagedItems[index]
                        if (item != null) {
                            when (item) {
                                is PagingItem.Header -> {
                                    Text(
                                        text = DateHeaders.label(context, item.epochMs),
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 10.dp)
                                    )
                                }
                                is PagingItem.Photo -> {
                                    PhotoThumbnailItem(
                                        item = item.item,
                                        onClick = { onOpenPhoto(item.item.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    state.pendingMergePrompt?.let { (_, pair) ->
        val name = pair.first
        MergePeopleDialog(
            name = name,
            onMerge = viewModel::confirmMerge,
            onKeepSeparate = viewModel::keepSeparate,
            onDismiss = viewModel::dismissMergeDialog
        )
    }
}

@Composable
private fun SearchEmptyState(query: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = stringResource(R.string.search_no_results, query),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.search_no_results_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun EmptyLibraryState() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = stringResource(R.string.empty_library_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.empty_library_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
