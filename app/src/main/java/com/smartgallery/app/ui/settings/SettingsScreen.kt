package com.smartgallery.app.ui.settings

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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.smartgallery.app.R
import com.smartgallery.app.data.preferences.UserPreferences
import com.smartgallery.app.data.repository.MediaRepository
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: MediaRepository,
    private val preferences: UserPreferences
) : ViewModel() {

    val hideDuplicates: StateFlow<Boolean> = preferences.hideDuplicatesOnTimeline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setHideDuplicates(hide: Boolean) {
        viewModelScope.launch { preferences.setHideDuplicatesOnTimeline(hide) }
    }

    fun reindex() {
        viewModelScope.launch { repository.startIndexing(force = true) }
    }

    fun reclassify() {
        viewModelScope.launch { repository.reclassify() }
    }
}

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val colors = LocalGalleryColors.current
    val hideDuplicates by viewModel.hideDuplicates.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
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
                text = stringResource(R.string.settings_title),
                style = GalleryTypography.LargeTitle,
                color = colors.labelPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Section 1: Privacy Group
            Column {
                SectionHeader(stringResource(R.string.settings_privacy_title))
                GroupedContainer {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = stringResource(R.string.settings_privacy),
                            style = GalleryTypography.Subhead,
                            color = colors.labelSecondary
                        )
                    }
                }
            }

            // Section 2: Library & Timeline
            Column {
                SectionHeader(stringResource(R.string.nav_photos))
                GroupedContainer {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhotoFilter,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.settings_hide_duplicates),
                                    style = GalleryTypography.Headline,
                                    color = colors.labelPrimary
                                )
                                Text(
                                    text = stringResource(R.string.settings_hide_duplicates_subtitle),
                                    style = GalleryTypography.Footnote,
                                    color = colors.labelSecondary
                                )
                            }
                        }
                        Switch(
                            checked = hideDuplicates,
                            onCheckedChange = viewModel::setHideDuplicates,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = colors.accent,
                                uncheckedThumbColor = Color.White,
                                uncheckedTrackColor = colors.tertiaryGrouped
                            )
                        )
                    }
                }
            }

            // Section 3: Maintenance & Tools
            Column {
                SectionHeader(stringResource(R.string.settings_maintenance))
                GroupedContainer {
                    val separator = colors.separator
                    Column {
                        SettingsActionRow(
                            icon = Icons.Outlined.Refresh,
                            title = stringResource(R.string.settings_reindex),
                            subtitle = stringResource(R.string.settings_reindex_body),
                            onClick = viewModel::reindex,
                            modifier = Modifier.drawBehind {
                                drawLine(
                                    color = separator,
                                    start = Offset(52.dp.toPx(), size.height),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = 0.5.dp.toPx()
                                )
                            }
                        )

                        SettingsActionRow(
                            icon = Icons.Outlined.AutoAwesome,
                            title = stringResource(R.string.reclassify),
                            subtitle = stringResource(R.string.settings_reclassify_body),
                            onClick = viewModel::reclassify
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    val colors = LocalGalleryColors.current
    Text(
        text = text,
        style = GalleryTypography.FootnoteMedium,
        color = colors.labelSecondary,
        modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun GroupedContainer(
    content: @Composable () -> Unit
) {
    val colors = LocalGalleryColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceCard)
    ) {
        content()
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalGalleryColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(22.dp)
            )
            Column {
                Text(
                    text = title,
                    style = GalleryTypography.Headline,
                    color = colors.labelPrimary
                )
                Text(
                    text = subtitle,
                    style = GalleryTypography.Footnote,
                    color = colors.labelSecondary
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowForwardIos,
            contentDescription = null,
            tint = colors.labelTertiary,
            modifier = Modifier.size(14.dp)
        )
    }
}
