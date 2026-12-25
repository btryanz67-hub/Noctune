package fr.spotifeur.presentation.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import fr.spotifeur.SpotifeurModel
import fr.spotifeur.data.preferences.AppSettings
import fr.spotifeur.presentation.screens.AlbumDetailScreen
import fr.spotifeur.presentation.screens.ArtistDetailScreen
import fr.spotifeur.presentation.screens.HomeScreen
import fr.spotifeur.presentation.screens.LibraryScreen
import fr.spotifeur.presentation.screens.PlaylistDetailScreen
import fr.spotifeur.presentation.screens.SearchScreen
import fr.spotifeur.presentation.screens.EqualizerScreen
import fr.spotifeur.presentation.screens.SettingsCategoryScreen
import fr.spotifeur.presentation.screens.SettingsScreen
import java.net.URLDecoder

@Composable
fun AppNavigation(
    model: SpotifeurModel,
    navController: NavHostController,
    paddingValues: PaddingValues,
    onSearchBarActiveChange: (Boolean) -> Unit,
) {
    // The tab chosen in the settings applies at the next start, not while navigating.
    val defaultTab = androidx.compose.runtime.remember { model.ui.settings.value.defaultTab }
    androidx.compose.runtime.DisposableEffect(navController) {
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, destination, _ ->
            fr.spotifeur.data.diagnostics.JankMonitor.route = destination.route?.substringBefore('/')?.substringBefore('?').orEmpty()
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    NavHost(
        navController = navController,
        startDestination = when (defaultTab) {
            AppSettings.TAB_SEARCH -> Screen.Search.route
            AppSettings.TAB_LIBRARY -> Screen.Library.route
            else -> Screen.Home.route
        },
        enterTransition = { aospSharedAxisEnter() },
        exitTransition = { aospSharedAxisExit() },
        popEnterTransition = { aospSharedAxisPopEnter() },
        popExitTransition = { aospSharedAxisPopExit() },
    ) {
        composable(
            Screen.Home.route,
            enterTransition = { mainRootEnterTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisEnter()) },
            exitTransition = { mainRootExitTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisExit()) },
            popEnterTransition = { mainRootEnterTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisPopEnter()) },
            popExitTransition = { mainRootExitTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisPopExit()) },
        ) { AfterFirstFrame { HomeScreen(model, navController, paddingValues) } }
        composable(
            Screen.Search.route,
            enterTransition = { mainRootEnterTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisEnter()) },
            exitTransition = { mainRootExitTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisExit()) },
            popEnterTransition = { mainRootEnterTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisPopEnter()) },
            popExitTransition = { mainRootExitTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisPopExit()) },
        ) { AfterFirstFrame { SearchScreen(model, navController, paddingValues, onSearchBarActiveChange) } }
        composable(
            Screen.Library.route,
            enterTransition = { mainRootEnterTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisEnter()) },
            exitTransition = { mainRootExitTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisExit()) },
            popEnterTransition = { mainRootEnterTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisPopEnter()) },
            popExitTransition = { mainRootExitTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisPopExit()) },
        ) { AfterFirstFrame { LibraryScreen(model, navController, paddingValues) } }
        composable(
            Screen.You.route,
            enterTransition = { mainRootEnterTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisEnter()) },
            exitTransition = { mainRootExitTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisExit()) },
            popEnterTransition = { mainRootEnterTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisPopEnter()) },
            popExitTransition = { mainRootExitTransition(initialState.destination.route, targetState.destination.route, aospSharedAxisPopExit()) },
        ) { AfterFirstFrame { fr.spotifeur.presentation.screens.YouScreen(model, navController, paddingValues) } }
        composable(Screen.Settings.route) { SettingsScreen(model, navController) }
        composable(Screen.History.route) { fr.spotifeur.presentation.screens.HistoryScreen(model, navController) }
        composable(Screen.Stats.route) { fr.noctune.stats.StatsScreen(model, navController) }
        composable(Screen.Recap.route) { fr.noctune.stats.RecapScreen(model, navController) }
        composable(Screen.GoogleSignIn.route) { fr.spotifeur.presentation.screens.GoogleSignInScreen(model, navController) }
        composable(
            Screen.Convert.route,
            arguments = listOf(navArgument("playlistId") { type = NavType.StringType }, navArgument("target") { type = NavType.StringType }),
        ) { entry ->
            val id = URLDecoder.decode(entry.arguments?.getString("playlistId").orEmpty(), "UTF-8")
            fr.spotifeur.presentation.screens.ConvertScreen(model, navController, id, entry.arguments?.getString("target").orEmpty())
        }
        composable(Screen.Equalizer.route) { EqualizerScreen(navController = navController, playerViewModel = model.ui) }
        composable(
            Screen.SettingsCategory.route,
            arguments = listOf(navArgument("categoryId") { type = NavType.StringType }),
        ) { entry -> SettingsCategoryScreen(model, navController, entry.arguments?.getString("categoryId").orEmpty()) }
        composable(
            Screen.PlaylistDetail.route,
            arguments = listOf(navArgument("playlistId") { type = NavType.StringType }),
        ) { entry ->
            val id = URLDecoder.decode(entry.arguments?.getString("playlistId").orEmpty(), "UTF-8")
            PlaylistDetailScreen(model, navController, id)
        }
        composable(
            Screen.AlbumDetail.route,
            arguments = listOf(navArgument("albumId") { type = NavType.LongType }),
        ) { entry -> AlbumDetailScreen(model, navController, entry.arguments?.getLong("albumId") ?: -1L) }
        composable(
            Screen.ArtistDetail.route,
            arguments = listOf(navArgument("artistId") { type = NavType.LongType }),
        ) { entry -> ArtistDetailScreen(model, navController, entry.arguments?.getLong("artistId") ?: -1L) }
    }
}

private enum class MainRootDirection {
    FORWARD,
    BACKWARD
}

// Base duration for bottom-nav switches at 1x — at 0.5x system scale = ~190 ms.
private const val BOTTOM_NAV_TRANSITION_DURATION = 220

// MD3 Expressive easing for bottom-nav switches
private val BottomNavEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private val MAIN_ROOT_TRANSITION_SPEC =
    tween<IntOffset>(durationMillis = BOTTOM_NAV_TRANSITION_DURATION, easing = BottomNavEasing)

private val MAIN_ROOT_FADE_IN_SPEC =
    tween<Float>(durationMillis = BOTTOM_NAV_TRANSITION_DURATION - 40, delayMillis = 40, easing = BottomNavEasing)

private val MAIN_ROOT_FADE_OUT_SPEC =
    tween<Float>(durationMillis = 110, easing = LinearEasing)

private fun mainRootDirection(
    fromRoute: String?,
    toRoute: String?
): MainRootDirection? {
    val fromIndex = mainRootRouteIndex(fromRoute) ?: return null
    val toIndex = mainRootRouteIndex(toRoute) ?: return null
    if (fromIndex == toIndex) return null
    return if (toIndex > fromIndex) MainRootDirection.FORWARD else MainRootDirection.BACKWARD
}

private fun mainRootEnterTransition(
    fromRoute: String?,
    toRoute: String?,
    fallback: EnterTransition
): EnterTransition = when (mainRootDirection(fromRoute, toRoute)) {
    // A short cross-fade with a hint of direction: two full screens sliding half a width each is what made tab switches hitch.
    MainRootDirection.FORWARD -> fadeIn(MAIN_ROOT_FADE_IN_SPEC) + slideInHorizontally(MAIN_ROOT_TRANSITION_SPEC) { (it * 0.05f).toInt() }
    MainRootDirection.BACKWARD -> fadeIn(MAIN_ROOT_FADE_IN_SPEC) + slideInHorizontally(MAIN_ROOT_TRANSITION_SPEC) { -(it * 0.05f).toInt() }
    null -> fallback
}

private fun mainRootExitTransition(
    fromRoute: String?,
    toRoute: String?,
    fallback: ExitTransition
): ExitTransition = when (mainRootDirection(fromRoute, toRoute)) {
    MainRootDirection.FORWARD -> fadeOut(MAIN_ROOT_FADE_OUT_SPEC)
    MainRootDirection.BACKWARD -> fadeOut(MAIN_ROOT_FADE_OUT_SPEC)
    null -> fallback
}


/**
 * Composes its content one frame late. A tab screen is built from nothing when it is opened; doing it in the frame
 * where the transition starts made that frame long. The screen is still transparent then, so nothing is missed.
 */
@androidx.compose.runtime.Composable
private fun AfterFirstFrame(content: @androidx.compose.runtime.Composable () -> Unit) {
    var ready by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { androidx.compose.runtime.withFrameNanos { }; ready = true }
    if (ready) content()
}
