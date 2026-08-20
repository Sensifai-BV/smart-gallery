package com.smartgallery.app.ui.detail

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.smartgallery.app.R
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.ui.photos.components.MultiPersonGroupDialog
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
class PhotoDetailViewModel @Inject constructor(
    private val repository: MediaRepository,
    savedStateHandle: androidx.lifecycle.SavedStateHandle
) : ViewModel() {
    val initialMediaId: Long = savedStateHandle.get<Long>("mediaId") ?: 0L
    val categoryKey: String? = savedStateHandle.get<String>("categoryKey")
    val clusterId: Long? = savedStateHandle.get<Long>("clusterId")

    val singleItem = repository.observeMediaFull(initialMediaId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val mediaList = when {
        clusterId != null && clusterId > 0L -> {
            repository.observeMediaForCluster(clusterId)
        }
        !categoryKey.isNullOrBlank() -> {
            val key = categoryKey
            when {
                key == "duplicates" -> repository.observeDuplicatesMedia()
                key.startsWith("city:") -> repository.observeByCity(key.removePrefix("city:"))
                key.startsWith("group:") -> repository.observeByPeopleGroup(key.removePrefix("group:"))
                key.startsWith("person:") -> repository.observeMediaForCluster(key.removePrefix("person:").toLongOrNull() ?: 0L)
                key == "places" -> repository.observeMedia()
                key == "documents" -> repository.observeDocuments()
                key == "people" -> repository.observeByStaticCategory("people")
                else -> repository.observeByKeyOrCategory(key)
            }
        }
        else -> repository.observeMedia()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun renamePerson(clusterId: Long, name: String) {
        viewModelScope.launch { repository.renamePerson(clusterId, name) }
    }

    fun updatePeopleGroup(mediaId: Long, label: String?) {
        viewModelScope.launch { repository.updatePeopleGroupLabel(mediaId, label) }
    }

    fun addTag(mediaId: Long, tag: String) {
        viewModelScope.launch { repository.addTag(mediaId, tag) }
    }

    fun removeTag(mediaId: Long, tag: String) {
        viewModelScope.launch { repository.removeTag(mediaId, tag) }
    }
}

@Composable
fun PhotoDetailScreen(
    onBack: () -> Unit,
    viewModel: PhotoDetailViewModel = hiltViewModel()
) {
    val mediaList by viewModel.mediaList.collectAsStateWithLifecycle()
    val singleItem by viewModel.singleItem.collectAsStateWithLifecycle()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val insetsController = WindowCompat.getInsetsController(window, view)
                insetsController.isAppearanceLightStatusBars = false
                insetsController.isAppearanceLightNavigationBars = false
            }
        }
    }

    val targetIndex = remember(mediaList, viewModel.initialMediaId) {
        mediaList.indexOfFirst { it.id == viewModel.initialMediaId }
    }

    if (targetIndex >= 0) {
        androidx.compose.runtime.key(viewModel.initialMediaId, "full_gallery") {
            PhotoDetailPagerContent(
                mediaList = mediaList,
                initialIndex = targetIndex,
                onBack = onBack,
                onRenamePerson = viewModel::renamePerson,
                onUpdatePeopleGroup = viewModel::updatePeopleGroup,
                onAddTag = viewModel::addTag,
                onRemoveTag = viewModel::removeTag
            )
        }
    } else if (singleItem != null) {
        androidx.compose.runtime.key(viewModel.initialMediaId, "single_preview") {
            PhotoDetailPagerContent(
                mediaList = listOf(singleItem!!),
                initialIndex = 0,
                onBack = onBack,
                onRenamePerson = viewModel::renamePerson,
                onUpdatePeopleGroup = viewModel::updatePeopleGroup,
                onAddTag = viewModel::addTag,
                onRemoveTag = viewModel::removeTag
            )
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoDetailPagerContent(
    mediaList: List<MediaItem>,
    initialIndex: Int,
    onBack: () -> Unit,
    onRenamePerson: (Long, String) -> Unit,
    onUpdatePeopleGroup: (Long, String?) -> Unit,
    onAddTag: (Long, String) -> Unit,
    onRemoveTag: (Long, String) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalGalleryColors.current
    var showInfo by remember { mutableStateOf(false) }
    var showChrome by remember { mutableStateOf(true) }
    var showGroupDialog by remember { mutableStateOf(false) }
    var renameFaceTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var showAddTagDialog by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (mediaList.size - 1).coerceAtLeast(0)),
        pageCount = { mediaList.size }
    )

    val currentItem = mediaList.getOrNull(pagerState.currentPage)

    var hasPromptedGroup by remember(currentItem?.id) { mutableStateOf(false) }
    LaunchedEffect(currentItem) {
        val media = currentItem
        if (media != null && !hasPromptedGroup && media.detectedFaces.size >= 2 && media.peopleGroupLabel.isNullOrBlank()) {
            hasPromptedGroup = true
            showGroupDialog = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1,
            key = { page -> mediaList[page].id }
        ) { page ->
            val media = mediaList[page]
            if (media.isVideo) {
                VideoPlayerItem(
                    media = media,
                    isPageSelected = (pagerState.currentPage == page),
                    onSingleTap = { showChrome = !showChrome },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                ZoomablePhotoItem(
                    media = media,
                    onSingleTap = { showChrome = !showChrome },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Top chrome: Close & Info in safe area (statusBars + cutout)
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.statusBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.content_desc_back),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable { showInfo = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.detail_info),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Bottom chrome: Share in safe area (navigationBars + cutout)
        AnimatedVisibility(
            visible = showChrome && currentItem != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.navigationBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0x66000000))
                        .clickable {
                            currentItem?.let { media ->
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = media.mimeType
                                    putExtra(Intent.EXTRA_STREAM, Uri.parse(media.uriString))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(share, context.getString(R.string.detail_share)))
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.detail_share),
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    if (showGroupDialog) {
        currentItem?.let { media ->
            MultiPersonGroupDialog(
                faces = media.detectedFaces,
                initialLabel = media.peopleGroupLabel,
                onConfirm = { groupName ->
                    onUpdatePeopleGroup(media.id, groupName)
                    showGroupDialog = false
                },
                onDismiss = { showGroupDialog = false }
            )
        }
    }

    if (showAddTagDialog) {
        var newTagText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddTagDialog = false },
            shape = RoundedCornerShape(14.dp),
            containerColor = colors.surfaceCard,
            modifier = Modifier
                .widthIn(max = 400.dp)
                .padding(horizontal = 20.dp)
                .imePadding(),
            title = {
                Text(
                    text = stringResource(R.string.add_tag),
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
                        if (newTagText.isEmpty()) {
                            Text(
                                text = stringResource(R.string.add_tag_hint),
                                style = GalleryTypography.Body,
                                color = colors.labelTertiary
                            )
                        }
                        BasicTextField(
                            value = newTagText,
                            onValueChange = { newTagText = it },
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
                        val trimmed = newTagText.trim()
                        if (trimmed.isNotBlank()) {
                            currentItem?.let { onAddTag(it.id, trimmed) }
                        }
                        showAddTagDialog = false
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
                    onClick = { showAddTagDialog = false },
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

    renameFaceTarget?.let { (clusterId, initialName) ->
        var draft by remember(clusterId) { mutableStateOf(initialName) }
        AlertDialog(
            onDismissRequest = { renameFaceTarget = null },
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
                            onRenamePerson(clusterId, trimmed)
                        }
                        renameFaceTarget = null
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
                    onClick = { renameFaceTarget = null },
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

    if (showInfo) {
        ModalBottomSheet(
            onDismissRequest = { showInfo = false },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
            containerColor = colors.surfaceCard
        ) {
            val media = currentItem
            if (media == null) {
                Text(
                    text = stringResource(R.string.not_available),
                    style = GalleryTypography.Body,
                    color = colors.labelSecondary,
                    modifier = Modifier.padding(24.dp)
                )
            } else {
                MetadataSheet(
                    media = media,
                    onRenameFace = { clusterId, currentName -> renameFaceTarget = clusterId to currentName },
                    onEditGroup = { showGroupDialog = true },
                    onAddTag = { showAddTagDialog = true },
                    onRemoveTag = { tag -> onRemoveTag(media.id, tag) }
                )
            }
        }
    }
}

@Composable
private fun ZoomablePhotoItem(
    media: MediaItem,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val request = remember(media.uriString) {
        ImageRequest.Builder(context)
            .data(Uri.parse(media.uriString))
            .crossfade(true)
            .build()
    }

    val zoomModifier = if (scale > 1.01f) {
        Modifier.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                val newScale = (scale * zoom).coerceIn(1f, 4f)
                scale = newScale
                if (newScale > 1f) {
                    offset += pan
                } else {
                    scale = 1f
                    offset = Offset.Zero
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        scale = if (scale > 1f) 1f else 2.5f
                        offset = Offset.Zero
                    }
                )
            }
            .then(zoomModifier),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            contentDescription = stringResource(R.string.content_desc_photo),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetadataSheet(
    media: MediaItem,
    onRenameFace: (Long, String) -> Unit,
    onEditGroup: () -> Unit,
    onAddTag: () -> Unit,
    onRemoveTag: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val colors = LocalGalleryColors.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.navigationBars
                    .union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Text(
            text = media.displayName,
            style = GalleryTypography.Title2,
            color = colors.labelPrimary
        )
        Text(
            text = media.relativePath,
            style = GalleryTypography.Footnote,
            color = colors.labelSecondary
        )

        Spacer(Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.detail_exif),
            style = GalleryTypography.Headline,
            color = colors.labelPrimary
        )
        MetaRow(stringResource(R.string.detail_camera), listOfNotNull(media.exif.cameraMake, media.exif.cameraModel).joinToString(" ").ifBlank { stringResource(R.string.not_available) })
        MetaRow(stringResource(R.string.detail_iso), media.exif.iso?.toString() ?: stringResource(R.string.not_available))
        MetaRow(stringResource(R.string.detail_shutter), media.exif.shutterSpeed ?: stringResource(R.string.not_available))
        MetaRow(stringResource(R.string.detail_aperture), media.exif.aperture ?: stringResource(R.string.not_available))
        MetaRow(
            stringResource(R.string.detail_resolution),
            if (media.width > 0) "${media.width} × ${media.height}" else stringResource(R.string.not_available)
        )
        MetaRow(stringResource(R.string.detail_file_size), formatSize(media.sizeBytes))
        MetaRow(
            stringResource(R.string.detail_timestamp),
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(media.dateTakenEpochMs))
        )
        val gps = media.exif.gps
        if (gps != null) {
            val label = listOfNotNull(media.exif.city, media.exif.country).joinToString(", ")
                .ifBlank { "${"%.5f".format(Locale.US, gps.latitude)}, ${"%.5f".format(Locale.US, gps.longitude)}" }
            MetaRow(stringResource(R.string.detail_gps), label)
            Box(
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.secondaryGrouped)
                    .clickable {
                        val uri = Uri.parse("geo:${gps.latitude},${gps.longitude}?q=${gps.latitude},${gps.longitude}")
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.detail_open_map),
                    style = GalleryTypography.SubheadBold,
                    color = colors.accent
                )
            }
        } else {
            MetaRow(stringResource(R.string.detail_gps), stringResource(R.string.not_available))
        }
        MetaRow(stringResource(R.string.detail_mime), media.mimeType)

        Spacer(Modifier.height(16.dp))

        Text(
            text = stringResource(R.string.detail_ai),
            style = GalleryTypography.Headline,
            color = colors.labelPrimary
        )
        if (media.processingStatus != ProcessingStatus.INDEXED) {
            Text(
                text = stringResource(R.string.detail_no_ai),
                style = GalleryTypography.Subhead,
                color = colors.labelSecondary,
                modifier = Modifier.padding(top = 8.dp)
            )
        } else {
            if (!media.primaryKey.isNullOrBlank()) {
                MetaRow(stringResource(R.string.detail_primary_key), media.primaryKey)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.people_group_label_title),
                    style = GalleryTypography.Body,
                    color = colors.labelSecondary
                )
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.secondaryGrouped)
                        .clickable(onClick = onEditGroup)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = media.peopleGroupLabel ?: stringResource(R.string.set_group),
                        style = GalleryTypography.SubheadBold,
                        color = colors.accent
                    )
                }
            }

            if (media.detectedObjects.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.detail_objects),
                    style = GalleryTypography.FootnoteMedium,
                    color = colors.labelSecondary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    media.detectedObjects.forEach { obj ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.secondaryGrouped)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${obj.label} ${stringResource(R.string.detail_confidence, (obj.confidence * 100).toInt())}",
                                style = GalleryTypography.Footnote,
                                color = colors.labelPrimary
                            )
                        }
                    }
                }
            }

            if (media.detectedFaces.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.detail_faces),
                    style = GalleryTypography.FootnoteMedium,
                    color = colors.labelSecondary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    media.detectedFaces.forEach { face ->
                        Box(
                            modifier = Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.secondaryGrouped)
                                .clickable {
                                    face.clusterId?.let { cid ->
                                        onRenameFace(cid, face.displayName.orEmpty())
                                    }
                                }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = face.displayName ?: stringResource(R.string.category_unnamed_person),
                                style = GalleryTypography.SubheadBold,
                                color = colors.accent
                            )
                        }
                    }
                }
            }

            if (media.ocrText.isNotBlank()) {
                Text(
                    text = stringResource(R.string.detail_ocr),
                    style = GalleryTypography.FootnoteMedium,
                    color = colors.labelSecondary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                )
                Text(
                    text = media.ocrText,
                    style = GalleryTypography.Body,
                    color = colors.labelPrimary,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.secondaryGrouped)
                        .clickable {
                            clipboardManager.setText(AnnotatedString(media.ocrText))
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(android.R.string.copy),
                        style = GalleryTypography.SubheadBold,
                        color = colors.accent
                    )
                }
            }

            Text(
                text = stringResource(R.string.detail_tags),
                style = GalleryTypography.FootnoteMedium,
                color = colors.labelSecondary,
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                media.tags.forEach { tag ->
                    Row(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.secondaryGrouped)
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = tag,
                            style = GalleryTypography.Subhead,
                            color = colors.labelPrimary
                        )
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clickable { onRemoveTag(tag) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.remove_tag),
                                tint = colors.labelSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.secondaryGrouped)
                        .clickable(onClick = onAddTag)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.add_tag),
                            style = GalleryTypography.SubheadBold,
                            color = colors.accent
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    val colors = LocalGalleryColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = GalleryTypography.Body,
            color = colors.labelSecondary
        )
        Text(
            text = value,
            style = GalleryTypography.Body,
            color = colors.labelPrimary,
            modifier = Modifier.padding(start = 16.dp)
        )
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1) String.format(Locale.US, "%.1f MB", mb) else String.format(Locale.US, "%.0f KB", kb)
}
