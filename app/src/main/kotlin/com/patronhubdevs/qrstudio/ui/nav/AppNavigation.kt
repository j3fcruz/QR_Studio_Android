package com.patronhubdevs.qrstudio.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.navArgument
import com.patronhubdevs.qrstudio.domain.shield.ShieldSettings
import com.patronhubdevs.qrstudio.feature.common.LocalShieldBridge
import com.patronhubdevs.qrstudio.feature.common.ShieldBridge
import com.patronhubdevs.qrstudio.feature.shield.ShieldRoute
import com.patronhubdevs.qrstudio.AppContainer
import com.patronhubdevs.qrstudio.feature.about.AboutRoute
import com.patronhubdevs.qrstudio.feature.create.CreateRoute
import com.patronhubdevs.qrstudio.feature.library.LibraryRoute
import com.patronhubdevs.qrstudio.feature.scan.ScanRoute
import com.patronhubdevs.qrstudio.feature.settings.SettingsRoute

enum class TopLevel(val route: String, val label: String, val icon: ImageVector) {
    SCAN("scan", "Scan", Icons.Rounded.QrCodeScanner),
    CREATE("create", "Create", Icons.Rounded.QrCode2),
    LIBRARY("library", "Library", Icons.Rounded.Folder),
    SHIELD("shield", "Shield", Icons.Rounded.Shield),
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
    val shieldSettings by container.data.shieldSettings.settings.collectAsStateWithLifecycle(initialValue = ShieldSettings())
    // Lets the scan and library sheets show a local verdict and open the full report; the address travels in memory, not in a route.
    val bridge = remember(shieldSettings.classifierEnabled, shieldSettings.allowOverrideDangerous) {
        ShieldBridge(
            quickAssess = { container.shield.quickLocal(it, shieldSettings.classifierEnabled) },
            inspect = { url -> container.shieldHandoff.offer(url); nav.navigateTopLevel(TopLevel.SHIELD) },
            allowOverrideDangerous = shieldSettings.allowOverrideDangerous,
        )
    }
    Scaffold(
        bottomBar = { AppBottomBar(selected = topLevelFor(entry?.destination?.route), onSelect = nav::navigateTopLevel) },
    ) { padding ->
        CompositionLocalProvider(LocalShieldBridge provides bridge) {
        NavHost(nav, startDestination = TopLevel.SCAN.route, modifier = Modifier.padding(padding)) {
            composable(TopLevel.SCAN.route) {
                ScanRoute(viewModel(factory = container.scanFactory()), container.reputation, onCreateFromItem = nav::navigateToEdit)
            }
            composable(
                CREATE_ROUTE,
                arguments = listOf(navArgument("itemId") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                CreateRoute(viewModel(factory = container.createFactory()), itemId = e.arguments?.getString("itemId"))
            }
            composable(TopLevel.LIBRARY.route) {
                LibraryRoute(viewModel(factory = container.libraryFactory()), container.reputation, onEdit = nav::navigateToEdit)
            }
            composable(TopLevel.SHIELD.route) { ShieldRoute(viewModel(factory = container.shieldFactory()), container.reputation) }
            composable(TopLevel.SETTINGS.route) {
                SettingsRoute(
                    viewModel(factory = container.settingsFactory()), container.reputation.isAvailable,
                    onOpenAbout = { nav.navigate(NavRoutes.ABOUT) { launchSingleTop = true } },
                )
            }
            composable(NavRoutes.ABOUT) { AboutRoute(onBack = { nav.popBackStack() }) }
        }
        }
    }
}
