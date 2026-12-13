package app.tapedeck.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import app.tapedeck.ui.books.BookDetailRoute
import app.tapedeck.ui.books.BooksRoute
import app.tapedeck.ui.music.MusicRoute
import app.tapedeck.ui.settings.SettingsRoute
import app.tapedeck.ui.share.ShareRoute
import app.tapedeck.ui.video.VideoRoute

private data class TopLevelTab(
    val pattern: String,
    val target: String,
    val labelRes: Int,
    val icon: ImageVector,
)

private val tabs = listOf(
    TopLevelTab(Routes.BOOKS, Routes.BOOKS, R.string.nav_books, Icons.Filled.Book),
    TopLevelTab(Routes.MUSIC, Routes.music(), R.string.nav_music, Icons.Filled.MusicNote),
    TopLevelTab(Routes.VIDEO, Routes.video(), R.string.nav_video, Icons.Filled.Videocam),
)

private val urlArgument = navArgument(Routes.URL_ARG) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

private fun NavBackStackEntry.isResumed(): Boolean = lifecycle.currentState == Lifecycle.State.RESUMED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TapedeckRoot(sharedUrl: String?, onSharedUrlConsumed: () -> Unit) {
    val nav = rememberNavController()
    val backStackEntry by nav.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val onTopLevel = tabs.any { tab -> destination?.hierarchy?.any { it.route == tab.pattern } == true }

    LaunchedEffect(sharedUrl) {
        if (sharedUrl != null) {
            nav.navigate(Routes.share(sharedUrl))
            onSharedUrlConsumed()
        }
    }

    Scaffold(
        topBar = {
            if (onTopLevel) {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name)) },
                    actions = {
                        IconButton(onClick = { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } }) {
                            Icon(
                                Icons.Filled.Settings,
                                contentDescription = stringResource(R.string.action_settings),
                            )
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (onTopLevel) {
                NavigationBar {
                    for (tab in tabs) {
                        NavigationBarItem(
                            selected = destination?.hierarchy?.any { it.route == tab.pattern } == true,
                            onClick = {
                                nav.navigate(tab.target) {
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
            startDestination = Routes.BOOKS,
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding(),
        ) {
            composable(Routes.BOOKS) { entry ->
                BooksRoute(onOpenBook = { bookId -> if (entry.isResumed()) nav.navigate(Routes.bookDetail(bookId)) })
            }
            composable(Routes.MUSIC, arguments = listOf(urlArgument)) { entry ->
                MusicRoute(prefillUrl = entry.arguments?.getString(Routes.URL_ARG))
            }
            composable(Routes.VIDEO, arguments = listOf(urlArgument)) { entry ->
                VideoRoute(prefillUrl = entry.arguments?.getString(Routes.URL_ARG))
            }
            composable(Routes.SETTINGS) {
                SettingsRoute(onBack = dropUnlessResumed { nav.popBackStack() })
            }
            composable(
                Routes.BOOK_DETAIL,
                arguments = listOf(
                    navArgument(Routes.BOOK_ID_ARG) { type = NavType.LongType },
                    urlArgument,
                ),
            ) { entry ->
                BookDetailRoute(
                    bookId = entry.arguments?.getLong(Routes.BOOK_ID_ARG) ?: 0L,
                    prefillUrl = entry.arguments?.getString(Routes.URL_ARG),
                    onBack = dropUnlessResumed { nav.popBackStack() },
                    onDeleted = {
                        if (nav.currentBackStackEntry?.id == entry.id) nav.popBackStack()
                    },
                )
            }
            composable(Routes.SHARE, arguments = listOf(urlArgument)) { entry ->
                ShareRoute(
                    url = entry.arguments?.getString(Routes.URL_ARG).orEmpty(),
                    onClose = dropUnlessResumed { nav.popBackStack() },
                    onOpenBook = { bookId, url ->
                        if (entry.isResumed()) {
                            nav.navigate(Routes.bookDetail(bookId, url)) {
                                popUpTo(Routes.SHARE) { inclusive = true }
                            }
                        }
                    },
                    onOpenMusic = { url ->
                        if (entry.isResumed()) {
                            nav.navigate(Routes.music(url)) {
                                popUpTo(nav.graph.findStartDestination().id)
                                launchSingleTop = true
                            }
                        }
                    },
                    onOpenVideo = { url ->
                        if (entry.isResumed()) {
                            nav.navigate(Routes.video(url)) {
                                popUpTo(nav.graph.findStartDestination().id)
                                launchSingleTop = true
                            }
                        }
                    },
                )
            }
        }
    }
}
