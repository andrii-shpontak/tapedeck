package app.tapedeck.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.tapedeck.R
import app.tapedeck.ui.activity.ActivityRoute
import app.tapedeck.ui.books.BookDetailRoute
import app.tapedeck.ui.flow.NewDownloadRoute
import app.tapedeck.ui.flow.ShareNoUrlRoute
import app.tapedeck.ui.history.HistoryRoute
import app.tapedeck.ui.settings.SettingsRoute
import kotlinx.coroutines.launch

private data class TopLevelTab(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
)

private val tabs = listOf(
    TopLevelTab(Routes.ACTIVITY, R.string.nav_activity, Icons.Filled.SwapVert),
    TopLevelTab(Routes.HISTORY, R.string.nav_history, Icons.Filled.History),
    TopLevelTab(Routes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings),
)

private val fabRoutes = setOf(Routes.ACTIVITY, Routes.HISTORY)

private fun NavBackStackEntry.isResumed(): Boolean = lifecycle.currentState == Lifecycle.State.RESUMED

@Composable
fun TapedeckRoot(sharedUrl: String?, onSharedUrlConsumed: () -> Unit) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val backStackEntry by nav.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val currentTab = tabs.firstOrNull { tab -> destination?.hierarchy?.any { it.route == tab.route } == true }
    val queuedMessage = stringResource(R.string.flow_queued)

    LaunchedEffect(sharedUrl) {
        if (sharedUrl != null) {
            nav.navigate(if (sharedUrl.isEmpty()) Routes.SHARE_NONE else Routes.flow(url = sharedUrl))
            onSharedUrlConsumed()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (currentTab != null && currentTab.route in fabRoutes) {
                ExtendedFloatingActionButton(
                    onClick = { if (backStackEntry?.isResumed() == true) nav.navigate(Routes.flow()) },
                    icon = { Icon(Icons.Filled.Download, contentDescription = null) },
                    text = { Text(stringResource(R.string.fab_download)) },
                )
            }
        },
        bottomBar = {
            if (currentTab != null) {
                NavigationBar {
                    for (tab in tabs) {
                        NavigationBarItem(
                            selected = tab == currentTab,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = nav,
            startDestination = Routes.ACTIVITY,
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding(),
        ) {
            composable(Routes.ACTIVITY) {
                ActivityRoute(snackbar = snackbar)
            }
            composable(Routes.HISTORY) { entry ->
                HistoryRoute(
                    snackbar = snackbar,
                    onOpenBook = { bookId -> if (entry.isResumed()) nav.navigate(Routes.bookDetail(bookId)) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsRoute(snackbar = snackbar)
            }
            composable(
                Routes.BOOK_DETAIL,
                arguments = listOf(navArgument(Routes.BOOK_ID_ARG) { type = NavType.LongType }),
            ) { entry ->
                val bookId = entry.arguments?.getLong(Routes.BOOK_ID_ARG) ?: Routes.NO_BOOK
                BookDetailRoute(
                    bookId = bookId,
                    snackbar = snackbar,
                    onBack = dropUnlessResumed { nav.popBackStack() },
                    onAddParts = { if (entry.isResumed()) nav.navigate(Routes.flow(bookId = bookId)) },
                    onDeleted = { if (nav.currentBackStackEntry?.id == entry.id) nav.popBackStack() },
                )
            }
            composable(
                Routes.FLOW,
                arguments = listOf(
                    navArgument(Routes.URL_ARG) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument(Routes.BOOK_ID_ARG) {
                        type = NavType.LongType
                        defaultValue = Routes.NO_BOOK
                    },
                ),
            ) { entry ->
                NewDownloadRoute(
                    url = entry.arguments?.getString(Routes.URL_ARG),
                    bookId = entry.arguments?.getLong(Routes.BOOK_ID_ARG)?.takeIf { it != Routes.NO_BOOK },
                    snackbar = snackbar,
                    onClose = dropUnlessResumed { nav.popBackStack() },
                    onQueued = {
                        nav.navigate(Routes.ACTIVITY) {
                            popUpTo(nav.graph.findStartDestination().id)
                            launchSingleTop = true
                        }
                        scope.launch { snackbar.showSnackbar(queuedMessage) }
                    },
                )
            }
            composable(Routes.SHARE_NONE) {
                ShareNoUrlRoute(onClose = dropUnlessResumed { nav.popBackStack() })
            }
        }
    }
}
