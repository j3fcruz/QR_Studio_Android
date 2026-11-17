package com.patronhubdevs.qrstudio.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.patronhubdevs.qrstudio.AppContainer
import com.patronhubdevs.qrstudio.feature.create.CreateRoute
import com.patronhubdevs.qrstudio.feature.library.LibraryRoute
import com.patronhubdevs.qrstudio.feature.scan.ScanRoute
import com.patronhubdevs.qrstudio.feature.settings.SettingsRoute

enum class TopLevel(val route: String, val label: String, val icon: ImageVector) {
    SCAN("scan", "Scan", Icons.Rounded.QrCodeScanner),
    CREATE("create", "Create", Icons.Rounded.QrCode2),
    LIBRARY("library", "Library", Icons.Rounded.Folder),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings),
}

private const val CREATE_ROUTE = "create?itemId={itemId}"

fun topLevelFor(route: String?): TopLevel? = NavRoutes.topLevelRoute(route)?.let { r -> TopLevel.values().first { it.route == r } }

@Composable
fun AppBottomBar(selected: TopLevel?, onSelect: (TopLevel) -> Unit, modifier: Modifier = Modifier) {
    NavigationBar(modifier.testTag("bottom_bar")) {
        TopLevel.values().forEach { item ->
            NavigationBarItem(
                selected = item == selected,
                onClick = { onSelect(item) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(item.label) },
                modifier = Modifier.testTag("tab_${item.route}"),
            )
        }
    }
}

private fun NavHostController.navigateTopLevel(target: TopLevel) {
    navigate(target.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun NavHostController.navigateToEdit(itemId: String) {
    navigate(NavRoutes.editRoute(itemId)) {
        popUpTo(graph.findStartDestination().id) { saveState = false }
        launchSingleTop = true
    }
}

@Composable
fun AppNavigation(container: AppContainer) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    Scaffold(
        bottomBar = { AppBottomBar(selected = topLevelFor(entry?.destination?.route), onSelect = nav::navigateTopLevel) },
    ) { padding ->
        NavHost(nav, startDestination = TopLevel.SCAN.route, modifier = Modifier.padding(padding)) {
            composable(TopLevel.SCAN.route) {
                ScanRoute(viewModel(factory = container.scanFactory()), container.reputation, container.settingsRepository, onCreateFromItem = nav::navigateToEdit)
            }
            composable(
                CREATE_ROUTE,
                arguments = listOf(navArgument("itemId") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                CreateRoute(viewModel(factory = container.createFactory()), itemId = e.arguments?.getString("itemId"))
            }
            composable(TopLevel.LIBRARY.route) {
                LibraryRoute(viewModel(factory = container.libraryFactory()), container.reputation, container.settingsRepository, onEdit = nav::navigateToEdit)
            }
            composable(TopLevel.SETTINGS.route) {
                SettingsRoute(viewModel(factory = container.settingsFactory()), container.reputation.isAvailable)
            }
        }
    }
}
