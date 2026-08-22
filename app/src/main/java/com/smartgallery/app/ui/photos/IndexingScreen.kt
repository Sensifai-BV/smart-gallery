package com.smartgallery.app.ui.photos

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartgallery.app.R
import com.smartgallery.app.ui.onboarding.requiredMediaPermissions
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors

@Composable
fun IndexingScreen(
    onFinished: () -> Unit,
    viewModel: IndexingViewModel = hiltViewModel()
) {
    val setupState by viewModel.setupState.collectAsStateWithLifecycle()
    val colors = LocalGalleryColors.current

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it }
        viewModel.onPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        viewModel.navigateToPhotos.collect {
            onFinished()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.statusBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                )
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            when (val state = setupState) {
                is SetupState.CheckingPermission,
                is SetupState.PermissionDenied -> {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = colors.destructive,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.permission_denied_title),
                        style = GalleryTypography.LargeTitle,
                        color = colors.labelPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.permission_denied_body),
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(48.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.accent)
                            .clickable { launcher.launch(requiredMediaPermissions()) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.permission_grant),
                            style = GalleryTypography.Headline,
                            color = Color.White
                        )
                    }
                }

                is SetupState.DownloadingModels -> {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.setup_downloading_models, (state.progressFraction * 100).toInt()),
                        style = GalleryTypography.LargeTitle,
                        color = colors.labelPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = state.statusMessage.ifBlank { stringResource(R.string.indexing_subtitle) },
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(36.dp))

                    if (!state.hasFailed) {
                        LinearProgressIndicator(
                            progress = { state.progressFraction },
                            color = colors.accent,
                            trackColor = colors.secondaryGrouped,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.setup_download_failed),
                            style = GalleryTypography.Subhead,
                            color = colors.destructive,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(24.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            TextButton(
                                onClick = viewModel::retryModelDownload,
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.retry),
                                    style = GalleryTypography.Headline,
                                    color = colors.accent
                                )
                            }
                            TextButton(
                                onClick = viewModel::skipModelDownload,
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.setup_continue_offline),
                                    style = GalleryTypography.Body,
                                    color = colors.labelSecondary
                                )
                            }
                        }
                    }
                }

                is SetupState.ScanningMedia -> {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.setup_scanning_library),
                        style = GalleryTypography.LargeTitle,
                        color = colors.labelPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.indexing_subtitle),
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(36.dp))
                    LinearProgressIndicator(
                        color = colors.accent,
                        trackColor = colors.secondaryGrouped,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                is SetupState.IndexingLibrary -> {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = stringResource(R.string.indexing_title),
                        style = GalleryTypography.LargeTitle,
                        color = colors.labelPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.indexing_subtitle),
                        style = GalleryTypography.Body,
                        color = colors.labelSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(36.dp))

                    if (state.total > 0) {
                        LinearProgressIndicator(
                            progress = { state.percent / 100f },
                            color = colors.accent,
                            trackColor = colors.secondaryGrouped,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.indexing_status, state.processed, state.total),
                            style = GalleryTypography.FootnoteMedium,
                            color = colors.accent
                        )
                    } else {
                        LinearProgressIndicator(
                            color = colors.accent,
                            trackColor = colors.secondaryGrouped,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.indexing_status_empty),
                            style = GalleryTypography.FootnoteMedium,
                            color = colors.labelSecondary
                        )
                    }

                    Spacer(Modifier.height(36.dp))

                    if (state.processed >= 1) {
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.secondaryGrouped)
                                .clickable(onClick = viewModel::onBrowseAnyway)
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.indexing_browse_anyway),
                                style = GalleryTypography.Headline,
                                color = colors.accent
                            )
                        }
                    }
                }

                is SetupState.Ready -> {
                    CircularProgressIndicator(color = colors.accent)
                }
            }
        }

        Text(
            text = stringResource(R.string.powered_by_sensifai),
            style = GalleryTypography.Caption1,
            color = colors.labelTertiary,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 16.dp)
        )
    }
}
