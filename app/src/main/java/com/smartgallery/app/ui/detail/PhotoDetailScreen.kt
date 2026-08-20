package com.smartgallery.app.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import com.smartgallery.app.R
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.core.model.ProcessingStatus
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.ui.photos.components.MultiPersonGroupDialog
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
    val mediaId: Long = savedStateHandle.get<Long>("mediaId") ?: 0L
    val item = repository.observeMediaFull(mediaId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun renamePerson(clusterId: Long, name: String) {
        viewModelScope.launch { repository.renamePerson(clusterId, name) }
    }

    fun updatePeopleGroup(label: String?) {
        viewModelScope.launch { repository.updatePeopleGroupLabel(mediaId, label) }
    }

    fun addTag(tag: String) {
        viewModelScope.launch { repository.addTag(mediaId, tag) }
    }

    fun removeTag(tag: String) {
        viewModelScope.launch { repository.removeTag(mediaId, tag) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PhotoDetailScreen(
    onBack: () -> Unit,
    viewModel: PhotoDetailViewModel = hiltViewModel()
) {
    val item by viewModel.item.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showInfo by remember { mutableStateOf(false) }
    var showGroupDialog by remember { mutableStateOf(false) }
    var renameFaceTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var showAddTagDialog by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    var hasPromptedGroup by remember(item?.id) { mutableStateOf(false) }
    LaunchedEffect(item) {
        val media = item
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
        item?.let { media ->
            val request = remember(media.uriString) {
                ImageRequest.Builder(context)
                    .data(Uri.parse(media.uriString))
                    .crossfade(true)
                    .allowHardware(false)
                    .build()
            }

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
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 4f)
                            if (scale > 1f) {
                                offset += pan
                            } else {
                                offset = Offset.Zero
                            }
                        }
                    }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.content_desc_back), tint = Color.White)
                }
                IconButton(onClick = { showInfo = true }) {
                    Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.detail_info), tint = Color.White)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = media.mimeType
                        putExtra(Intent.EXTRA_STREAM, Uri.parse(media.uriString))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(share, context.getString(R.string.detail_share)))
                }) {
                    Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.detail_share), tint = Color.White)
                }
            }
        }
    }

    if (showGroupDialog) {
        item?.let { media ->
            MultiPersonGroupDialog(
                faces = media.detectedFaces,
                initialLabel = media.peopleGroupLabel,
                onConfirm = { groupName ->
                    viewModel.updatePeopleGroup(groupName)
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
            title = { Text(stringResource(R.string.add_tag)) },
            text = {
                OutlinedTextField(
                    value = newTagText,
                    onValueChange = { newTagText = it },
                    label = { Text(stringResource(R.string.add_tag_hint)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = newTagText.trim()
                    if (trimmed.isNotBlank()) {
                        viewModel.addTag(trimmed)
                    }
                    showAddTagDialog = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showAddTagDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    renameFaceTarget?.let { (clusterId, initialName) ->
        var draft by remember(clusterId) { mutableStateOf(initialName) }
        AlertDialog(
            onDismissRequest = { renameFaceTarget = null },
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
                        viewModel.renamePerson(clusterId, trimmed)
                    }
                    renameFaceTarget = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameFaceTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showInfo) {
        ModalBottomSheet(
            onDismissRequest = { showInfo = false },
            sheetState = sheetState
        ) {
            val media = item
            if (media == null) {
                Text(stringResource(R.string.not_available), modifier = Modifier.padding(24.dp))
            } else {
                MetadataSheet(
                    media = media,
                    onRenameFace = { clusterId, currentName -> renameFaceTarget = clusterId to currentName },
                    onEditGroup = { showGroupDialog = true },
                    onAddTag = { showAddTagDialog = true },
                    onRemoveTag = viewModel::removeTag
                )
            }
        }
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Text(media.displayName, style = MaterialTheme.typography.titleLarge)
        Text(
            text = media.relativePath,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.detail_exif), style = MaterialTheme.typography.titleMedium)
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
            AssistChip(
                onClick = {
                    val uri = Uri.parse("geo:${gps.latitude},${gps.longitude}?q=${gps.latitude},${gps.longitude}")
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                },
                label = { Text(stringResource(R.string.detail_open_map)) }
            )
        } else {
            MetaRow(stringResource(R.string.detail_gps), stringResource(R.string.not_available))
        }
        MetaRow(stringResource(R.string.detail_mime), media.mimeType)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.detail_ai), style = MaterialTheme.typography.titleMedium)
        if (media.processingStatus != ProcessingStatus.INDEXED) {
            Text(
                stringResource(R.string.detail_no_ai),
                style = MaterialTheme.typography.bodyMedium,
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
                    stringResource(R.string.people_group_label_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AssistChip(
                    onClick = onEditGroup,
                    label = {
                        Text(
                            media.peopleGroupLabel ?: stringResource(R.string.set_group)
                        )
                    }
                )
            }

            if (media.detectedObjects.isNotEmpty()) {
                Text(stringResource(R.string.detail_objects), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    media.detectedObjects.forEach { obj ->
                        AssistChip(
                            onClick = {},
                            label = {
                                Text("${obj.label} ${stringResource(R.string.detail_confidence, (obj.confidence * 100).toInt())}")
                            }
                        )
                    }
                }
            }
            if (media.detectedFaces.isNotEmpty()) {
                Text(stringResource(R.string.detail_faces), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    media.detectedFaces.forEach { face ->
                        AssistChip(
                            onClick = {
                                face.clusterId?.let { cid ->
                                    onRenameFace(cid, face.displayName.orEmpty())
                                }
                            },
                            label = { Text(face.displayName ?: stringResource(R.string.category_unnamed_person)) }
                        )
                    }
                }
            }
            if (media.ocrText.isNotBlank()) {
                Text(stringResource(R.string.detail_ocr), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                Text(
                    text = media.ocrText,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                AssistChip(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(media.ocrText))
                    },
                    label = { Text(stringResource(android.R.string.copy)) }
                )
            }

            Text(stringResource(R.string.detail_tags), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                media.tags.forEach { tag ->
                    InputChip(
                        selected = false,
                        onClick = {},
                        label = { Text(tag) },
                        trailingIcon = {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.remove_tag),
                                modifier = Modifier.clickable { onRemoveTag(tag) }
                            )
                        }
                    )
                }
                AssistChip(
                    onClick = onAddTag,
                    label = { Text(stringResource(R.string.add_tag)) },
                    leadingIcon = {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                    }
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp))
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1) String.format(Locale.US, "%.1f MB", mb) else String.format(Locale.US, "%.0f KB", kb)
}
