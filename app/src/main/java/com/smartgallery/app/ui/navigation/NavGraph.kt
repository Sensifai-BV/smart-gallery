package com.smartgallery.app.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.smartgallery.app.R
import com.smartgallery.app.ui.categories.CategoriesScreen
import com.smartgallery.app.ui.categories.CategoryBrowserScreen
import com.smartgallery.app.ui.categories.PersonBrowserScreen
import com.smartgallery.app.ui.detail.PhotoDetailScreen
import com.smartgallery.app.ui.onboarding.PermissionScreen
import com.smartgallery.app.ui.photos.IndexingScreen
import com.smartgallery.app.ui.photos.PhotosGridScreen
import com.smartgallery.app.ui.settings.SettingsScreen
import com.smartgallery.app.ui.theme.GalleryTypography
import com.smartgallery.app.ui.theme.LocalGalleryColors

@Composable
fun SmartGalleryNavGraph(
    initialHasOnboarded: Boolean,
    initialHasPermission: Boolean,
    navController: NavHostController = rememberNavController()
) {
    val start = if (initialHasPermission) Screen.Indexing.route else Screen.Onboarding.route
    NavHost(
        navController = navController,
        startDestination = start,
        enterTransition = { fadeIn() },
        exitTransition = { fadeOut() }
    ) {
        composable(Screen.Onboarding.route) {
            PermissionScreen(
                onFinished = {
                    navController.navigate(Screen.Indexing.route) {
                        popUpTo(Screen.Onboarding.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Indexing.route) {
            IndexingScreen(
                onFinished = {
                    navController.navigate(Screen.Photos.route) {
                        popUpTo(Screen.Indexing.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Photos.route) {
            MainScaffold(navController = navController, selected = Screen.Photos.route) { padding ->
                PhotosGridScreen(
                    onOpenPhoto = { id -> navController.navigate(Screen.Detail.create(id)) },
                    contentPadding = padding
                )
            }
        }
        composable(Screen.Categories.route) {
            MainScaffold(navController = navController, selected = Screen.Categories.route) { padding ->
                CategoriesScreen(
                    onOpenCategory = { key -> navController.navigate(Screen.Category.create(key)) },
                    onOpenPerson = { id -> navController.navigate(Screen.Person.create(id)) },
                    contentPadding = padding
                )
            }
        }
        composable(Screen.Settings.route) {
            MainScaffold(navController = navController, selected = Screen.Settings.route) { padding ->
                SettingsScreen(contentPadding = padding)
            }
        }
        composable(
            route = Screen.Detail.route,
            arguments = listOf(
                navArgument("mediaId") { type = NavType.LongType },
                navArgument("categoryKey") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("clusterId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) {
            PhotoDetailScreen(onBack = { navController.popBackStack() })
        }
        composable(
            route = Screen.Person.route,
            arguments = listOf(navArgument("clusterId") { type = NavType.LongType })
        ) { backStackEntry ->
            val clusterId = backStackEntry.arguments?.getLong("clusterId") ?: -1L
            PersonBrowserScreen(
                onOpenPhoto = { id -> navController.navigate(Screen.Detail.create(id, clusterId = clusterId)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = Screen.Category.route,
            arguments = listOf(navArgument("key") { type = NavType.StringType })
        ) { backStackEntry ->
            val key = backStackEntry.arguments?.getString("key").orEmpty()
            CategoryBrowserScreen(
                onOpenPhoto = { id -> navController.navigate(Screen.Detail.create(id, categoryKey = key)) },
                onBack = { navController.popBackStack() }
            )
        }
    }
}

private data class TabData(
    val route: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val labelRes: Int
)

@Composable
private fun MainScaffold(
    navController: NavHostController,
    selected: String,
    content: @Composable (PaddingValues) -> Unit
) {
    val backStack by navController.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val tabs = remember {
        listOf(
            TabData(Screen.Photos.route, Icons.Filled.Photo, Icons.Outlined.Photo, R.string.nav_photos),
            TabData(Screen.Categories.route, Icons.Filled.Collections, Icons.Outlined.Collections, R.string.nav_categories),
            TabData(Screen.Settings.route, Icons.Filled.Settings, Icons.Outlined.Settings, R.string.nav_settings)
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            val colors = LocalGalleryColors.current
            val separatorColor = colors.separator
            val barBg = colors.barBackground

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawLine(
                            color = separatorColor,
                            start = Offset(0f, 0f),
                            end = Offset(size.width, 0f),
                            strokeWidth = 0.5.dp.toPx()
                        )
                    }
                    .background(barBg)
                    .windowInsetsPadding(
                        WindowInsets.navigationBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                    )
                    .height(49.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { tab ->
                        val isSelected = destination?.hierarchy?.any { it.route == tab.route } == true || selected == tab.route
                        val icon = if (isSelected) tab.selectedIcon else tab.unselectedIcon
                        val tint = if (isSelected) colors.accent else colors.labelSecondary

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(49.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = stringResource(tab.labelRes),
                                tint = tint,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = stringResource(tab.labelRes),
                                style = GalleryTypography.Caption2,
                                color = tint,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    ) { scaffoldPadding ->
        content(scaffoldPadding)
    }
}
