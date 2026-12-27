package com.example.offlinegallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.offlinegallery.ui.detail.PhotoDetailRoute
import com.example.offlinegallery.ui.gallery.GalleryRoute
import com.example.offlinegallery.ui.search.SearchRoute
import com.example.offlinegallery.ui.video.VideoGalleryRoute
import com.example.offlinegallery.ui.video.VideoPlayerRoute
import com.example.offlinegallery.ui.settings.SettingsRoute
import com.example.offlinegallery.ui.settings.OfflineAiSettingsRoute
import com.example.offlinegallery.ui.settings.StorageSettingsRoute
import com.example.offlinegallery.ui.theme.OfflineGalleryTheme
import dagger.hilt.android.AndroidEntryPoint

/** Single-activity Compose host with navigation between gallery, semantic search, and photo detail. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OfflineGalleryTheme {
                val navController = rememberNavController()
                val openPhoto: (Long, List<Long>) -> Unit = { id, ids ->
                    navController.navigate("detail/$id")
                    navController.currentBackStackEntry?.savedStateHandle?.set("viewerIds", ids.toLongArray())
                }
                NavHost(
                    navController = navController,
                    startDestination = ROUTE_GALLERY
                ) {
                    composable(ROUTE_GALLERY) {
                        GalleryRoute(
                            onPhotoClick = openPhoto,
                            onVideosClick = { navController.navigate(ROUTE_VIDEOS) },
                            onSettingsClick = { navController.navigate(ROUTE_SETTINGS) },
                            onSearchClick = {
                                navController.navigate(ROUTE_SEARCH)
                            }
                        )
                    }
                    composable(ROUTE_SEARCH) {
                        SearchRoute(
                            onBack = { navController.popBackStack() },
                            onPhotoClick = openPhoto
                        )
                    }
                    composable(ROUTE_VIDEOS) {
                        VideoGalleryRoute(
                            onBack = { navController.popBackStack() },
                            onVideoClick = { id -> navController.navigate("video/$id") }
                        )
                    }
                    composable(ROUTE_SETTINGS) {
                        SettingsRoute(
                            onBack = { navController.popBackStack() },
                            onOfflineAi = { navController.navigate(ROUTE_AI_SETTINGS) },
                            onStorage = { navController.navigate(ROUTE_STORAGE) }
                        )
                    }
                    composable(ROUTE_AI_SETTINGS) {
                        OfflineAiSettingsRoute(onBack = { navController.popBackStack() })
                    }
                    composable(ROUTE_STORAGE) {
                        StorageSettingsRoute(onBack = { navController.popBackStack() })
                    }
                    composable(
                        route = ROUTE_VIDEO,
                        arguments = listOf(navArgument("videoId") { type = NavType.LongType })
                    ) { entry ->
                        VideoPlayerRoute(
                            videoId = checkNotNull(entry.arguments).getLong("videoId"),
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(
                        route = ROUTE_DETAIL,
                        arguments = listOf(
                            navArgument("mediaStoreId") { type = NavType.LongType }
                        )
                    ) { entry ->
                        PhotoDetailRoute(
                            viewerIds = entry.savedStateHandle.get<LongArray>("viewerIds"),
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val ROUTE_GALLERY = "gallery"
        const val ROUTE_SEARCH = "search"
        const val ROUTE_DETAIL = "detail/{mediaStoreId}"
        const val ROUTE_VIDEOS = "videos"
        const val ROUTE_VIDEO = "video/{videoId}"
        const val ROUTE_SETTINGS = "settings"
        const val ROUTE_AI_SETTINGS = "settings/offline-ai"
        const val ROUTE_STORAGE = "settings/storage"
    }
}
