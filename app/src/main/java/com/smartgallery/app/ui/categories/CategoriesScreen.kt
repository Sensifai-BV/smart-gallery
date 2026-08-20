package com.smartgallery.app.ui.categories

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBackIos
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors

@Composable
fun CategoriesScreen(
    onOpenCategory: (String) -> Unit,
    onOpenPerson: (Long) -> Unit,
    contentPadding: PaddingValues,
    viewModel: CategoriesViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var renameTarget by remember { mutableStateOf<FaceCluster?>(null) }
    val colors = LocalGalleryColors.current
    val layoutDirection = LocalLayoutDirection.current

    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()
    val startCutout = cutoutPadding.calculateStartPadding(layoutDirection)
    val endCutout = cutoutPadding.calculateEndPadding(layoutDirection)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Safe top header: Status bar + Cutout inset owner
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.statusBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
        ) {
            Text(
                text = stringResource(R.string.nav_categories),
                style = GalleryTypography.LargeTitle,
                color = colors.labelPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            )
        }

        if (state.empty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.categories_empty),
                    style = GalleryTypography.Body,
                    color = colors.labelSecondary,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(
                    top = 4.dp,
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                    start = 16.dp + startCutout,
                    end = 16.dp + endCutout
                ),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // 1. People section
                if (state.people.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        SectionHeader(stringResource(R.string.categories_people))
                    }
                    item(span = { GridItemSpan(2) }) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 0.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(state.people, key = { it.id }) { person ->
                                PersonAvatarItem(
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

                // 2. People Groups
                if (state.groups.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        SectionHeader(stringResource(R.string.albums_people_groups))
                    }
                    items(state.groups, key = { "grp_${it.key}" }) { bucket ->
                        AlbumTile(
                            bucket = bucket,
                            onClick = { onOpenCategory(bucket.key) }
                        )
                    }
                }

                // 3. Static / Family Albums
                if (state.families.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        SectionHeader(stringResource(R.string.categories_title))
                    }
                    items(state.families, key = { "fam_${it.key}" }) { bucket ->
                        AlbumTile(
                            bucket = bucket,
                            onClick = { onOpenCategory(bucket.key) }
                        )
                    }
                }

                // 4. Dynamic Keys / Places / Duplicates
                if (state.duplicates != null || state.keys.isNotEmpty() || state.places.isNotEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        SectionHeader(stringResource(R.string.albums_keys_section))
                    }
                    if (state.duplicates != null) {
                        item(key = "key_duplicates") {
                            AlbumTile(
                                bucket = state.duplicates!!,
                                onClick = { onOpenCategory(state.duplicates!!.key) }
                            )
                        }
                    }
                    items(state.keys, key = { "key_${it.key}" }) { bucket ->
                        AlbumTile(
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
            shape = RoundedCornerShape(14.dp),
            containerColor = colors.surfaceCard,
            modifier = Modifier
                .widthIn(max = 400.dp)
                .padding(horizontal = 20.dp)
                .imePadding(),
            title = {
                Text(
                    text = stringResource(R.string.rename_person),
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
            },
            text = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.secondaryGrouped)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) {
                            Text(
                                text = stringResource(R.string.rename_person_hint),
                                style = GalleryTypography.Body,
                                color = colors.labelTertiary
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            singleLine = true,
                            textStyle = GalleryTypography.Body.copy(color = colors.labelPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = draft.trim()
                        if (trimmed.isNotEmpty()) {
                            viewModel.rename(target.id, trimmed)
                        }
                        renameTarget = null
                    },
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
                    onClick = { renameTarget = null },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary
                    )
                }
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
private fun SectionHeader(text: String) {
    val colors = LocalGalleryColors.current
    Text(
        text = text,
        style = GalleryTypography.Title2,
        color = colors.labelPrimary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun PersonAvatarItem(
    cluster: FaceCluster,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val colors = LocalGalleryColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(80.dp)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = cluster.coverUriString?.let(Uri::parse),
            contentDescription = stringResource(R.string.content_desc_person),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(colors.secondaryGrouped, CircleShape)
        )
        Text(
            text = cluster.displayName ?: stringResource(R.string.category_unnamed_person),
            style = GalleryTypography.SubheadBold,
            color = colors.labelPrimary,
            modifier = Modifier.padding(top = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.category_item_count, cluster.memberCount),
            style = GalleryTypography.Footnote,
            color = colors.labelSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun AlbumTile(
    bucket: CategoryBucket,
    onClick: () -> Unit
) {
    val colors = LocalGalleryColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = bucket.coverUriString?.let(Uri::parse),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.secondaryGrouped)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = localizedBucketTitle(bucket),
            style = GalleryTypography.SubheadBold,
            color = colors.labelPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.category_item_count, bucket.itemCount),
            style = GalleryTypography.Footnote,
            color = colors.labelSecondary,
            maxLines = 1
        )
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

@Composable
fun CategoryBrowserScreen(
    onOpenPhoto: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: CategoryBrowserViewModel = hiltViewModel()
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val colors = LocalGalleryColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Safe top navigation bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.statusBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .height(44.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .height(44.dp)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBackIos,
                    contentDescription = stringResource(R.string.back),
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.back),
                    style = GalleryTypography.Body,
                    color = colors.accent,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = viewModel.title.replaceFirstChar { it.uppercase() },
                style = GalleryTypography.Headline,
                color = colors.labelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(48.dp))
        }

        MediaGrid(items = items, onOpenPhoto = onOpenPhoto)
    }
}

@Composable
fun PersonBrowserScreen(
    onOpenPhoto: (Long) -> Unit,
    onBack: () -> Unit,
    viewModel: PersonBrowserViewModel = hiltViewModel()
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val cluster by viewModel.cluster.collectAsStateWithLifecycle()
    var showRename by remember { mutableStateOf(false) }
    val colors = LocalGalleryColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Safe top navigation bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.statusBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .height(44.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .height(44.dp)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBackIos,
                    contentDescription = stringResource(R.string.back),
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.back),
                    style = GalleryTypography.Body,
                    color = colors.accent,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = cluster?.displayName ?: stringResource(R.string.category_unnamed_person),
                style = GalleryTypography.Headline,
                color = colors.labelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .height(44.dp)
                    .clickable { showRename = true }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.rename_person),
                    style = GalleryTypography.Body,
                    color = colors.accent
                )
            }
        }

        MediaGrid(items = items, onOpenPhoto = onOpenPhoto)
    }

    if (showRename) {
        var draft by remember(cluster?.displayName) { mutableStateOf(cluster?.displayName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            shape = RoundedCornerShape(14.dp),
            containerColor = colors.surfaceCard,
            modifier = Modifier
                .widthIn(max = 400.dp)
                .padding(horizontal = 20.dp)
                .imePadding(),
            title = {
                Text(
                    text = stringResource(R.string.rename_person),
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
            },
            text = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.secondaryGrouped)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) {
                            Text(
                                text = stringResource(R.string.rename_person_hint),
                                style = GalleryTypography.Body,
                                color = colors.labelTertiary
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            singleLine = true,
                            textStyle = GalleryTypography.Body.copy(color = colors.labelPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = draft.trim()
                        if (trimmed.isNotEmpty()) {
                            viewModel.rename(trimmed)
                        }
                        showRename = false
                    },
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
                    onClick = { showRename = false },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary
                    )
                }
            }
        )
    }
}

@Composable
private fun MediaGrid(items: List<MediaItem>, onOpenPhoto: (Long) -> Unit) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(top = 2.dp, bottom = navBottom + 8.dp, start = 0.dp, end = 0.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(items, key = { it.id }) { item ->
            PhotoThumbnailItem(item = item, onClick = { onOpenPhoto(item.id) })
        }
    }
}
