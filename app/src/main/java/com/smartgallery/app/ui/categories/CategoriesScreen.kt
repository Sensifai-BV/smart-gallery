package com.smartgallery.app.ui.categories

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.smartgallery.app.R
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.FaceCluster
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.ui.photos.components.MergePeopleDialog
import com.smartgallery.app.ui.photos.components.PhotoThumbnailItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(
    onOpenCategory: (String) -> Unit,
    onOpenPerson: (Long) -> Unit,
    contentPadding: PaddingValues,
    viewModel: CategoriesViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var renameTarget by remember { mutableStateOf<FaceCluster?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
    ) {
        TopAppBar(title = { Text(stringResource(R.string.categories_title)) })

        if (state.empty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.categories_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (state.people.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        SectionTitle(stringResource(R.string.categories_people))
                    }
                    item(span = { GridItemSpan(2) }) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(state.people, key = { it.id }) { person ->
                                PersonChip(
                                    cluster = person,
                                    onClick = {
                                        if (person.displayName.isNullOrBlank()) {
                                            renameTarget = person
                                        } else {
                                            onOpenPerson(person.id)
                                        }
                                    },
                                    onLongClick = { renameTarget = person }
                                )
                            }
                        }
                    }
                }

                if (state.groups.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        SectionTitle(stringResource(R.string.albums_people_groups))
                    }
                    items(state.groups, key = { "grp_${it.key}" }) { bucket ->
                        CategoryCard(
                            bucket = bucket,
                            onClick = { onOpenCategory(bucket.key) }
                        )
                    }
                }

                if (state.families.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        SectionTitle(stringResource(R.string.categories_title))
                    }
                    items(state.families, key = { "fam_${it.key}" }) { bucket ->
                        CategoryCard(
                            bucket = bucket,
                            onClick = { onOpenCategory(bucket.key) }
                        )
                    }
                }

                if (state.duplicates != null || state.keys.isNotEmpty() || state.places.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        SectionTitle(stringResource(R.string.albums_keys_section))
                    }
                    if (state.duplicates != null) {
                        item(key = "key_duplicates") {
                            CategoryCard(
                                bucket = state.duplicates!!,
                                onClick = { onOpenCategory(state.duplicates!!.key) }
                            )
                        }
                    }
                    items(state.keys, key = { "key_${it.key}" }) { bucket ->
                        CategoryCard(
                            bucket = bucket,
                            onClick = { onOpenCategory(bucket.key) }
                        )
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        var draft by remember(target.id) { mutableStateOf(target.displayName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.rename_person)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text(stringResource(R.string.rename_person_hint)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = draft.trim()
                    if (trimmed.isNotEmpty()) {
                        viewModel.rename(target.id, trimmed)
                    }
                    renameTarget = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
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
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

@Composable
private fun PersonChip(
    cluster: FaceCluster,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(84.dp)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = cluster.coverUriString?.let(Uri::parse),
            contentDescription = stringResource(R.string.content_desc_person),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
        )
        Text(
            text = cluster.displayName ?: stringResource(R.string.category_unnamed_person),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 6.dp),
            maxLines = 1
        )
        Text(
            text = stringResource(R.string.category_item_count, cluster.memberCount),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CategoryCard(
    bucket: CategoryBucket,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column {
            AsyncImage(
                model = bucket.coverUriString?.let(Uri::parse),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.3f)
            )
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = localizedBucketTitle(bucket),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1
                )
                Text(
                    text = stringResource(R.string.category_item_count, bucket.itemCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun localizedBucketTitle(bucket: CategoryBucket): String {
    if (bucket.localizedTitle != null) return bucket.localizedTitle
    return when (bucket.key) {
        "videos" -> stringResource(R.string.category_videos)
        "animals" -> stringResource(R.string.category_animals)
        "food" -> stringResource(R.string.category_food)
        "vehicles" -> stringResource(R.string.category_vehicles)
        "nature" -> stringResource(R.string.category_nature)
        "travel" -> stringResource(R.string.category_travel)
        "screenshots" -> stringResource(R.string.category_screenshots)
        "documents" -> stringResource(R.string.category_documents)
        "ids" -> stringResource(R.string.category_ids)
        "memes" -> stringResource(R.string.category_memes)
        "fashion" -> stringResource(R.string.category_fashion)
        "chats" -> stringResource(R.string.category_chats)
        "classroom" -> stringResource(R.string.category_classroom)
        "whiteboard" -> stringResource(R.string.category_whiteboard)
        "wallpapers" -> stringResource(R.string.category_wallpapers)
        "portraits" -> stringResource(R.string.category_portraits)
        "landscapes" -> stringResource(R.string.category_landscapes)
        "fun" -> stringResource(R.string.category_fun)
        "architecture" -> stringResource(R.string.category_architecture)
        "receipts" -> stringResource(R.string.category_receipts)
        "people" -> stringResource(R.string.category_people)
        "places" -> stringResource(R.string.categories_places)
        "duplicates" -> stringResource(R.string.album_duplicates)
        else -> bucket.key.replaceFirstChar { it.uppercase() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryBrowserScreen(
    onOpenPhoto: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: CategoryBrowserViewModel = hiltViewModel()
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(viewModel.title.replaceFirstChar { it.uppercase() }) },
            navigationIcon = {
                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            }
        )
        MediaGrid(items = items, onOpenPhoto = onOpenPhoto)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonBrowserScreen(
    onOpenPhoto: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: PersonBrowserViewModel = hiltViewModel()
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val cluster by viewModel.cluster.collectAsStateWithLifecycle()
    var showRename by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(cluster?.displayName ?: stringResource(R.string.category_unnamed_person))
            },
            navigationIcon = {
                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            },
            actions = {
                TextButton(onClick = { showRename = true }) { Text(stringResource(R.string.rename_person)) }
            }
        )
        MediaGrid(items = items, onOpenPhoto = onOpenPhoto)
    }
    if (showRename) {
        var draft by remember { mutableStateOf(cluster?.displayName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text(stringResource(R.string.rename_person)) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = draft.trim()
                    if (trimmed.isNotEmpty()) {
                        viewModel.rename(trimmed)
                    }
                    showRename = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun MediaGrid(items: List<MediaItem>, onOpenPhoto: (Long) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(items, key = { it.id }) { item ->
            PhotoThumbnailItem(item = item, onClick = { onOpenPhoto(item.id) })
        }
    }
}
