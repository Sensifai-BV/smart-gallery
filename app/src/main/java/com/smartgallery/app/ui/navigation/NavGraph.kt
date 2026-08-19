package com.smartgallery.app.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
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
import com.smartgallery.app.ui.photos.IndexingScreen
import com.smartgallery.app.ui.categories.CategoriesScreen
import com.smartgallery.app.ui.categories.CategoryBrowserScreen
import com.smartgallery.app.ui.categories.PersonBrowserScreen
import com.smartgallery.app.ui.detail.PhotoDetailScreen
import com.smartgallery.app.ui.onboarding.PermissionScreen
import com.smartgallery.app.ui.photos.PhotosGridScreen
import com.smartgallery.app.ui.settings.SettingsScreen

@Composable
fun SmartGalleryNavGraph(
    initialHasOnboarded: Boolean,
    initialHasPermission: Boolean,
    navController: NavHostController = rememberNavController()
) {
    // If permission already granted, skip onboarding pages entirely and go to Loading/Photos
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
            arguments = listOf(navArgument("mediaId") { type = NavType.LongType })
        ) {
            PhotoDetailScreen(onBack = { navController.popBackStack() })
        }
        composable(
            route = Screen.Person.route,
            arguments = listOf(navArgument("clusterId") { type = NavType.LongType })
        ) {
            PersonBrowserScreen(
                onOpenPhoto = { id -> navController.navigate(Screen.Detail.create(id)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = Screen.Category.route,
            arguments = listOf(navArgument("key") { type = NavType.StringType })
        ) {
            CategoryBrowserScreen(
                onOpenPhoto = { id -> navController.navigate(Screen.Detail.create(id)) },
                onBack = { navController.popBackStack() }
            )
        }
    }
}

@Composable
private fun MainScaffold(
    navController: NavHostController,
    selected: String,
    content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit
) {
    val backStack by navController.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val tabs = listOf(
        Triple(Screen.Photos.route, Icons.Outlined.Photo, R.string.nav_photos),
        Triple(Screen.Categories.route, Icons.Outlined.Collections, R.string.nav_categories),
        Triple(Screen.Settings.route, Icons.Outlined.Settings, R.string.nav_settings)
    )
    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEach { (route, icon, label) ->
                    val selectedTab = destination?.hierarchy?.any { it.route == route } == true || selected == route
                    NavigationBarItem(
                        selected = selectedTab,
                        onClick = {
                            navController.navigate(route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(icon, contentDescription = stringResource(label)) },
                        label = { Text(stringResource(label)) }
                    )
                }
            }
        }
    ) { padding ->
        content(padding)
    }
}
