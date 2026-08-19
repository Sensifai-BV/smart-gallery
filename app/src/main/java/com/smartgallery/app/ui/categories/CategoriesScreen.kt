package com.smartgallery.app.ui.categories

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.LocationOn

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import com.smartgallery.app.core.model.TimelineEvent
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
            Text(
                text = stringResource(R.string.categories_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(24.dp)
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.people.isNotEmpty()) {
                    item {
                        SectionTitle(stringResource(R.string.categories_people))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(state.people, key = { it.id }) { person ->
                                PersonChip(
                                    cluster = person,
                                    onClick = { onOpenPerson(person.id) },
                                    onLongClick = { renameTarget = person }
                                )
                            }
                        }
                    }
                }
                if (state.objects.isNotEmpty()) {
                    item {
                        SectionTitle(stringResource(R.string.categories_objects))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(state.objects, key = { it.key }) { bucket ->
                                CategoryCard(bucket = bucket, onClick = { onOpenCategory(bucket.key) })
                            }
                        }
                    }
                }
                if (state.documents.isNotEmpty()) {
                    item {
                        SectionTitle(stringResource(R.string.categories_documents))
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            state.documents.forEach { bucket ->
                                DocumentRow(bucket = bucket, onClick = { onOpenCategory(bucket.key) })
                            }
                        }
                    }
                }
                if (state.places.isNotEmpty()) {
                    item {
                        SectionTitle(stringResource(R.string.categories_places))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(state.places, key = { it.key }) { bucket ->
                                PlaceCard(bucket = bucket, onClick = { onOpenCategory(bucket.key) })
                            }
                        }
                    }
                }
                if (state.events.isNotEmpty()) {
                    item {
                        SectionTitle(stringResource(R.string.categories_events))
                    }
                    items(state.events, key = { it.id }) { event ->
                        EventRow(event)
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
                    viewModel.rename(target.id, draft)
                    renameTarget = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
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
private fun CategoryCard(bucket: CategoryBucket, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.width(148.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        AsyncImage(
            model = bucket.coverUriString?.let(Uri::parse),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.3f)
        )
        Column(modifier = Modifier.padding(12.dp)) {
            Text(localizedBucketTitle(bucket), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.category_item_count, bucket.itemCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DocumentRow(bucket: CategoryBucket, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(localizedBucketTitle(bucket), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.category_item_count, bucket.itemCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PlaceCard(bucket: CategoryBucket, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.width(160.dp),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column {
            AsyncImage(
                model = bucket.coverUriString?.let(Uri::parse),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
            )
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(bucket.titleResHint, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(
                        stringResource(R.string.category_item_count, bucket.itemCount),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

@Composable
private fun EventRow(event: TimelineEvent) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = event.coverUriString?.let(Uri::parse),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(12.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column {
            val title = when (event.title) {
                "event_weekend" -> stringResource(R.string.event_weekend)
                "event_trip" -> stringResource(R.string.event_trip)
                else -> event.title
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.category_item_count, event.itemCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun localizedBucketTitle(bucket: CategoryBucket): String {
    return when (bucket.titleResHint) {
        "category_vehicles" -> stringResource(R.string.category_vehicles)
        "category_animals" -> stringResource(R.string.category_animals)
        "category_food" -> stringResource(R.string.category_food)
        "category_architecture" -> stringResource(R.string.category_architecture)
        "category_nature" -> stringResource(R.string.category_nature)
        "category_screenshots" -> stringResource(R.string.category_screenshots)
        "category_documents" -> stringResource(R.string.category_documents)
        "category_receipts" -> stringResource(R.string.category_receipts)
        else -> bucket.titleResHint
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
            title = { Text(viewModel.title.ifBlank { stringResource(R.string.categories_title) }) },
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
                    viewModel.rename(draft)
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
