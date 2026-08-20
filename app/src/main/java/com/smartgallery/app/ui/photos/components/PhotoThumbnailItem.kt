package com.smartgallery.app.ui.photos.components

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.size.Precision
import com.smartgallery.app.R
import com.smartgallery.app.core.model.MediaItem
import com.smartgallery.app.ui.theme.LocalGalleryColors

@Composable
fun PhotoThumbnailItem(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalGalleryColors.current
    val request = remember(item.uriString, item.dateModifiedEpochMs) {
        ImageRequest.Builder(context)
            .data(Uri.parse(item.uriString))
            .size(256, 256)
            .precision(Precision.INEXACT)
            .allowHardware(true)
            .crossfade(100)
            .memoryCacheKey("thumb-${item.mediaStoreId}-${item.dateModifiedEpochMs}")
            .diskCacheKey("thumb-${item.mediaStoreId}-${item.dateModifiedEpochMs}")
            .build()
    }
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .background(colors.secondaryGrouped, RectangleShape)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = request,
            contentDescription = stringResource(R.string.content_desc_thumbnail),
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
            modifier = Modifier.fillMaxSize()
        )
        UnanalyzedBadge(
            status = item.processingStatus,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
        )
        if (item.isVideo) {
            Icon(
                imageVector = Icons.Outlined.PlayCircle,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .size(20.dp)
            )
        }
    }
}
