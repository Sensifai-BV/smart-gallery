package com.smartgallery.app.ui.onboarding

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.smartgallery.app.R
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors
import kotlinx.coroutines.launch

enum class PermissionPhase {
    INTRO,
    RATIONALE,
    PERMANENTLY_DENIED,
    GRANTED
}

fun requiredMediaPermissions(): Array<String> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
    } else {
        arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.ACCESS_MEDIA_LOCATION
        )
    }
}

fun hasMediaAccess(context: android.content.Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    } else {
        context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}

@Composable
fun PermissionScreen(
    onFinished: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val colors = LocalGalleryColors.current
    val pages = listOf(
        OnboardingPage(
            icon = Icons.Outlined.Lock,
            title = stringResource(R.string.onboarding_privacy_title),
            body = stringResource(R.string.onboarding_privacy_body)
        ),
        OnboardingPage(
            icon = Icons.Outlined.Psychology,
            title = stringResource(R.string.onboarding_ai_title),
            body = stringResource(R.string.onboarding_ai_body)
        ),
        OnboardingPage(
            icon = Icons.Outlined.Search,
            title = stringResource(R.string.onboarding_search_title),
            body = stringResource(R.string.onboarding_search_body)
        )
    )
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    var phase by remember {
        mutableStateOf(if (hasMediaAccess(context)) PermissionPhase.GRANTED else PermissionPhase.INTRO)
    }
    var denialCount by remember { mutableIntStateOf(0) }
    var isCompleting by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (hasMediaAccess(context)) {
            isCompleting = true
            viewModel.complete(onFinished)
        }
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val imagesGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            result[Manifest.permission.READ_MEDIA_IMAGES] == true
        } else {
            result[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        if (imagesGranted) {
            phase = PermissionPhase.GRANTED
            isCompleting = true
            viewModel.complete(onFinished)
        } else {
            denialCount += 1
            phase = if (denialCount >= 2) {
                PermissionPhase.PERMANENTLY_DENIED
            } else {
                PermissionPhase.RATIONALE
            }
        }
    }

    if (isCompleting) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = colors.accent)
        }
        return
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
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Spacer(Modifier.height(12.dp))
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "${stringResource(R.string.app_name)} • ${stringResource(R.string.powered_by_sensifai)}",
                    style = GalleryTypography.FootnoteMedium,
                    color = colors.accent
                )
                Text(
                    text = stringResource(R.string.onboarding_title),
                    style = GalleryTypography.LargeTitle,
                    color = colors.labelPrimary,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    text = stringResource(R.string.onboarding_subtitle),
                    style = GalleryTypography.Body,
                    color = colors.labelSecondary,
                    modifier = Modifier.padding(top = 8.dp)
                )
                Spacer(Modifier.height(20.dp))
                HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
                    OnboardingCard(pages[page])
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    repeat(pages.size) { index ->
                        val selected = pagerState.currentPage == index
                        Box(
                            modifier = Modifier
                                .padding(4.dp)
                                .size(if (selected) 8.dp else 6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) colors.accent
                                    else colors.labelTertiary
                                )
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            AnimatedContent(targetState = phase, label = "perm-phase") { current ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (current) {
                        PermissionPhase.INTRO, PermissionPhase.GRANTED -> {
                            PrimaryActionButton(
                                text = stringResource(R.string.permission_grant),
                                onClick = {
                                    if (hasMediaAccess(context)) viewModel.complete(onFinished)
                                    else launcher.launch(requiredMediaPermissions())
                                }
                            )

                            if (pagerState.currentPage < pages.lastIndex) {
                                SecondaryActionButton(
                                    text = stringResource(R.string.next),
                                    onClick = {
                                        scope.launch {
                                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                        }
                                    }
                                )
                            }
                        }
                        PermissionPhase.RATIONALE -> {
                            Text(
                                text = stringResource(R.string.permission_rationale_title),
                                style = GalleryTypography.Headline,
                                color = colors.labelPrimary
                            )
                            Text(
                                text = stringResource(R.string.permission_rationale_body),
                                style = GalleryTypography.Subhead,
                                color = colors.labelSecondary
                            )
                            PrimaryActionButton(
                                text = stringResource(R.string.permission_grant),
                                onClick = { launcher.launch(requiredMediaPermissions()) }
                            )
                            SecondaryActionButton(
                                text = stringResource(R.string.permission_not_now),
                                onClick = { phase = PermissionPhase.INTRO }
                            )
                        }
                        PermissionPhase.PERMANENTLY_DENIED -> {
                            Text(
                                text = stringResource(R.string.permission_permanently_denied_title),
                                style = GalleryTypography.Headline,
                                color = colors.labelPrimary
                            )
                            Text(
                                text = stringResource(R.string.permission_permanently_denied_body),
                                style = GalleryTypography.Subhead,
                                color = colors.labelSecondary
                            )
                            PrimaryActionButton(
                                text = stringResource(R.string.permission_open_settings),
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    )
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(intent)
                                }
                            )
                            SecondaryActionButton(
                                text = stringResource(R.string.retry),
                                onClick = { launcher.launch(requiredMediaPermissions()) }
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class OnboardingPage(
    val icon: ImageVector,
    val title: String,
    val body: String
)

@Composable
private fun OnboardingCard(page: OnboardingPage) {
    val colors = LocalGalleryColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.secondaryGrouped)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = page.icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = page.title,
                style = GalleryTypography.Title2,
                color = colors.labelPrimary
            )
            Text(
                text = page.body,
                style = GalleryTypography.Subhead,
                color = colors.labelSecondary,
                textAlign = TextAlign.Start
            )
        }
    }
}

@Composable
private fun PrimaryActionButton(
    text: String,
    onClick: () -> Unit
) {
    val colors = LocalGalleryColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.accent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = GalleryTypography.Headline,
            color = Color.White
        )
    }
}

@Composable
private fun SecondaryActionButton(
    text: String,
    onClick: () -> Unit
) {
    val colors = LocalGalleryColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.secondaryGrouped)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = GalleryTypography.Headline,
            color = colors.accent
        )
    }
}
