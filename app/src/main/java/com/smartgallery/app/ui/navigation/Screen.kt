package com.smartgallery.app.ui.navigation

sealed class Screen(val route: String) {
    data object Onboarding : Screen("onboarding")
    data object Indexing : Screen("indexing")
    data object Photos : Screen("photos")
    data object Categories : Screen("categories")
    data object Settings : Screen("settings")
    data object Detail : Screen("detail/{mediaId}?categoryKey={categoryKey}&clusterId={clusterId}") {
        fun create(
            mediaId: Long,
            categoryKey: String? = null,
            clusterId: Long? = null
        ): String {
            val catParam = if (!categoryKey.isNullOrBlank()) "&categoryKey=${android.net.Uri.encode(categoryKey)}" else ""
            val clusterParam = if (clusterId != null && clusterId > 0) "&clusterId=$clusterId" else ""
            return "detail/$mediaId?$catParam$clusterParam"
        }
    }
    data object Person : Screen("person/{clusterId}") {
        fun create(clusterId: Long): String = "person/$clusterId"
    }
    data object Category : Screen("category/{key}") {
        fun create(key: String): String = "category/${android.net.Uri.encode(key)}"
    }
}

object Routes {
    const val GRAPH_ROOT = "root"
    const val GRAPH_MAIN = "main"
}
