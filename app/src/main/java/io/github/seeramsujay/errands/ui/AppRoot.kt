package io.github.seeramsujay.errands.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.seeramsujay.errands.AppController
import io.github.seeramsujay.errands.ui.screens.ErrandsScreen
import io.github.seeramsujay.errands.ui.screens.HomePickerScreen
import io.github.seeramsujay.errands.ui.screens.InStoreScreen
import io.github.seeramsujay.errands.ui.screens.MapScreen
import io.github.seeramsujay.errands.ui.screens.RouteScreen
import io.github.seeramsujay.errands.ui.screens.SettingsScreen
import io.github.seeramsujay.errands.ui.screens.StoreEditorScreen
import io.github.seeramsujay.errands.ui.screens.StoresScreen

val LocalController = staticCompositionLocalOf<AppController> { error("no controller") }
val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState> { error("no snackbar") }
val LocalNav = staticCompositionLocalOf<NavHostController> { error("no nav") }

object Routes {
    const val ERRANDS = "errands"
    const val MAP = "map"
    const val STORES = "stores"
    const val SETTINGS = "settings"
    const val ROUTE = "route"
    const val IN_STORE = "instore"
    const val STORE = "store/{id}"
    const val HOME = "home"
    fun store(id: String?) = "store/${id ?: "new"}"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selected: ImageVector)

private val tabs = listOf(
    Tab(Routes.ERRANDS, "Errands", Icons.Outlined.Checklist, Icons.Rounded.Checklist),
    Tab(Routes.MAP, "Map", Icons.Outlined.Map, Icons.Rounded.Map),
    Tab(Routes.STORES, "Stores", Icons.Outlined.Storefront, Icons.Rounded.Storefront),
    Tab(Routes.SETTINGS, "Settings", Icons.Outlined.Settings, Icons.Rounded.Settings),
)

@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val controller = LocalController.current
    LaunchedEffect(Unit) { for (m in controller.messages) snackbar.showSnackbar(m) }

    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val showBar = tabs.any { it.route == current }

    CompositionLocalProvider(LocalSnackbar provides snackbar, LocalNav provides nav) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                AnimatedVisibility(showBar, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        tabs.forEach { tab ->
                            val sel = current == tab.route
                            NavigationBarItem(
                                selected = sel,
                                onClick = {
                                    nav.navigate(tab.route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(if (sel) tab.selected else tab.icon, null) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            },
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        ) { padding ->
            NavHost(
                nav, startDestination = Routes.ERRANDS,
                modifier = Modifier.fillMaxSize(),
                enterTransition = { fadeIn(tween(220)) + scaleIn(initialScale = 0.98f) },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { fadeOut(tween(160)) + scaleOut(targetScale = 0.98f) },
            ) {
                composable(Routes.ERRANDS) { ErrandsScreen(padding) }
                composable(Routes.MAP) { MapScreen(padding) }
                composable(Routes.STORES) { StoresScreen(padding) }
                composable(Routes.SETTINGS) { SettingsScreen(padding) }
                composable(
                    Routes.ROUTE,
                    enterTransition = { slideInHorizontally { it / 3 } + fadeIn() },
                    popExitTransition = { slideOutHorizontally { it / 3 } + fadeOut() },
                ) { RouteScreen() }
                composable(
                    Routes.IN_STORE,
                    enterTransition = { slideInVertically { it / 4 } + fadeIn() },
                    popExitTransition = { slideOutVertically { it / 4 } + fadeOut() },
                ) { InStoreScreen() }
                composable(
                    Routes.STORE,
                    enterTransition = { slideInHorizontally { it / 3 } + fadeIn() },
                    popExitTransition = { slideOutHorizontally { it / 3 } + fadeOut() },
                ) { e -> StoreEditorScreen(e.arguments?.getString("id")?.takeIf { it != "new" }) }
                composable(
                    Routes.HOME,
                    enterTransition = { slideInHorizontally { it / 3 } + fadeIn() },
                    popExitTransition = { slideOutHorizontally { it / 3 } + fadeOut() },
                ) { HomePickerScreen() }
            }
        }
    }
}
