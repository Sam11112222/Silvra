package xyz.sam1112220.silvra

import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import xyz.sam1112220.silvra.ui.LocalAppHaze
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import xyz.sam1112220.silvra.ui.GLASS_BAR_HEIGHT
import xyz.sam1112220.silvra.ui.GlassTabBar
import xyz.sam1112220.silvra.ui.LocalBottomInset
import xyz.sam1112220.silvra.ui.isIos
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import xyz.sam1112220.silvra.data.Prefs
import xyz.sam1112220.silvra.data.Repo
import xyz.sam1112220.silvra.ui.BrowseScreen
import xyz.sam1112220.silvra.ui.DetailScreen
import xyz.sam1112220.silvra.ui.HomeScreen
import xyz.sam1112220.silvra.ui.OobeScreen
import xyz.sam1112220.silvra.ui.RemoteScreen
import xyz.sam1112220.silvra.ui.SearchScreen
import xyz.sam1112220.silvra.ui.SettingsScreen
import xyz.sam1112220.silvra.ui.CloudflareScreen
import xyz.sam1112220.silvra.ui.SilvraTheme
import xyz.sam1112220.silvra.ui.UpdateDialog
import android.net.Uri

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && Prefs.oobeDone) Repo.refresh()
        setContent { SilvraTheme { Root(); UpdateDialog() } }
    }

    override fun onResume() {
        super.onResume()
        // Back from "install unknown apps": continue the pending update install.
        xyz.sam1112220.silvra.core.update.Updater.onResume(this)
    }
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", R.string.tab_home, Icons.Outlined.Home),
    Tab("library", R.string.tab_library, Icons.Outlined.Folder),
    Tab("search", R.string.tab_search, Icons.Outlined.Search),
    Tab("remote", R.string.tab_remote, Icons.Outlined.Cast),
    Tab("settings", R.string.tab_settings, Icons.Outlined.Settings),
)

@Composable
private fun Root() {
    var oobe by remember { mutableStateOf(!Prefs.oobeDone) }
    if (oobe) {
        OobeScreen(onDone = { Prefs.oobeDone = true; oobe = false })
        return
    }
    // One silent update check per session, after the first-run setup.
    LaunchedEffect(Unit) { xyz.sam1112220.silvra.core.update.Updater.checkOnStartup() }
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { Repo.notices.collect { snackbar.showSnackbar(it) } }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val ios = isIos()
    val onTab = tabs.any { it.route == route }
    val goTo: (String) -> Unit = { r -> nav.navigate(r) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true } }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            // Pixel: Material 3 navigation bar with its pill indicator. iOS: the floating glass bar below, over the content.
            if (onTab && !ios) NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(selected = route == t.route, onClick = { goTo(t.route) },
                        icon = { Icon(t.icon, null) }, label = { Text(stringResource(t.label)) })
                }
            }
        },
    ) { pad ->
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val floating = ios && onTab
        // Content runs under the floating glass bar; screens keep this much free space at the end of their lists.
        val inset = if (floating) GLASS_BAR_HEIGHT + 24.dp + navBottom else if (ios) navBottom else 0.dp
        // iOS: content is edge to edge (glass top bars handle the status bar) and is the live-blur source of the
        // floating tab bar. Pixel: padded by the Scaffold exactly as before.
        val appHaze = remember { HazeState() }
        Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalBottomInset provides inset, LocalAppHaze provides appHaze) {
        NavHost(nav, startDestination = "home", modifier = if (ios) Modifier.haze(appHaze) else Modifier.padding(pad)) {
            composable("home") { HomeScreen(open = { nav.navigate("detail/" + Uri.encode(it)) }) }
            composable("library") { BrowseScreen() }
            composable("search") { SearchScreen(open = { nav.navigate("detail/" + Uri.encode(it)) }) }
            composable("remote") { RemoteScreen() }
            composable("settings") { SettingsScreen(openCloudflare = { nav.navigate("cloudflare") }) }
            composable("cloudflare") { CloudflareScreen(back = { nav.popBackStack() }) }
            composable("detail/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { b ->
                DetailScreen(b.arguments?.getString("id").orEmpty(), back = { nav.popBackStack() })
            }
        }
        }
        if (floating) CompositionLocalProvider(LocalAppHaze provides appHaze) { GlassTabBar(
            items = tabs.map { it.icon to stringResource(it.label) },
            selected = tabs.indexOfFirst { it.route == route }.coerceAtLeast(0),
            onSelect = { goTo(tabs[it].route) },
            modifier = Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, bottom = 12.dp + navBottom),
        ) }
        }
    }
}
