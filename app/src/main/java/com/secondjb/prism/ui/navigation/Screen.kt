package com.secondjb.prism.ui.navigation

import com.secondjb.prism.ui.icons.PrismIcons
import androidx.compose.ui.graphics.vector.ImageVector

sealed class Screen(
    val route: String,
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    data object Main : Screen(
        route = "main",
        title = "Home",
        selectedIcon = PrismIcons.Filled.Home,
        unselectedIcon = PrismIcons.Outlined.Home
    )

    data object Library : Screen(
        route = "library",
        title = "Your Library",
        selectedIcon = PrismIcons.Filled.LibraryMusic,
        unselectedIcon = PrismIcons.Outlined.LibraryMusic
    )

    data object Settings : Screen(
        route = "settings",
        title = "Settings",
        selectedIcon = PrismIcons.Filled.Settings,
        unselectedIcon = PrismIcons.Outlined.Settings
    )

    data object Stats : Screen(
        route = "stats",
        title = "Listening Stats",
        selectedIcon = PrismIcons.Filled.Equalizer,
        unselectedIcon = PrismIcons.Filled.Equalizer
    )

    companion object {
        val bottomNavItems: List<Screen>
            get() = listOf(Main, Library, Settings)
    }
}
