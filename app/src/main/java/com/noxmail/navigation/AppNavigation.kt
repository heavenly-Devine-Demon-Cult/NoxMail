package com.noxmail.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.noxmail.AppContainer
import com.noxmail.presentation.addresses.AddressesScreen
import com.noxmail.presentation.addresses.AddressesViewModel
import com.noxmail.presentation.components.NoxIcons
import com.noxmail.presentation.history.HistoryScreen
import com.noxmail.presentation.history.HistoryViewModel
import com.noxmail.presentation.inbox.InboxScreen
import com.noxmail.presentation.inbox.InboxViewModel
import com.noxmail.presentation.onboarding.OnboardingScreen
import com.noxmail.presentation.onboarding.OnboardingViewModel
import com.noxmail.presentation.reader.ReaderScreen
import com.noxmail.presentation.reader.ReaderViewModel
import com.noxmail.presentation.settings.SettingsScreen
import com.noxmail.presentation.settings.SettingsViewModel
import com.noxmail.presentation.theme.NoxBackground
import com.noxmail.presentation.theme.NoxBorder
import com.noxmail.presentation.theme.NoxPrimary
import com.noxmail.presentation.theme.NoxPrimarySoft
import com.noxmail.presentation.theme.NoxSurface
import com.noxmail.presentation.theme.NoxTextSecondary

private data class Tab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val TABS = listOf(
    Tab(Routes.INBOX, "Inbox", NoxIcons.Inbox),
    Tab(Routes.ADDRESSES, "Addresses", NoxIcons.At),
    Tab(Routes.HISTORY, "History", NoxIcons.History),
    Tab(Routes.SETTINGS, "Settings", NoxIcons.Tune),
)

/**
 * Root of the NoxMail UI: a single Scaffold with the four-tab bottom bar (hidden on Onboarding
 * and in the full-screen Reader) and a NavHost. ViewModels are created per destination from the
 * manual [AppContainer].
 */
@Composable
fun NoxMailRoot(container: AppContainer) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = Routes.isTab(currentRoute)
    val startDestination = remember {
        if (container.repository.hasApiKey()) Routes.INBOX else Routes.ONBOARDING
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            // Keep one entry per tab, restoring scroll/state when returning to a visited tab.
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = NoxBackground,
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Top,
        ),
        bottomBar = {
            if (showBottomBar) {
                NoxBottomBar(
                    currentRoute = currentRoute,
                    onSelect = ::navigateToTab,
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            composable(Routes.ONBOARDING) {
                val viewModel: OnboardingViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { OnboardingViewModel(container.repository) }
                    },
                )
                OnboardingScreen(
                    viewModel = viewModel,
                    onCompleted = {
                        navController.navigate(Routes.INBOX) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(Routes.INBOX) {
                val viewModel: InboxViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { InboxViewModel(container.repository) }
                    },
                )
                InboxScreen(
                    viewModel = viewModel,
                    onOpenMessage = { email, messageId ->
                        navController.navigate(Routes.reader(email, messageId))
                    },
                    onOpenSettings = { navigateToTab(Routes.SETTINGS) },
                )
            }

            composable(Routes.ADDRESSES) {
                val viewModel: AddressesViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { AddressesViewModel(container.repository) }
                    },
                )
                AddressesScreen(viewModel = viewModel)
            }

            composable(Routes.HISTORY) {
                val viewModel: HistoryViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { HistoryViewModel(container.repository) }
                    },
                )
                HistoryScreen(viewModel = viewModel)
            }

            composable(Routes.SETTINGS) {
                val viewModel: SettingsViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { SettingsViewModel(container.repository) }
                    },
                )
                SettingsScreen(
                    viewModel = viewModel,
                    onKeyRemoved = {
                        navController.navigate(Routes.ONBOARDING) {
                            // Removing the key ends the session: drop the start destination (and
                            // everything above it, including saved tab state).
                            popUpTo(navController.graph.findStartDestination().id) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                route = Routes.READER_PATTERN,
                arguments = listOf(
                    navArgument(Routes.EMAIL_ARG) { type = NavType.StringType },
                    navArgument(Routes.MESSAGE_ID_ARG) { type = NavType.StringType },
                ),
            ) { entry ->
                val email = Routes.decodeArgument(entry.arguments?.getString(Routes.EMAIL_ARG)).orEmpty()
                val messageId = Routes.decodeArgument(entry.arguments?.getString(Routes.MESSAGE_ID_ARG))
                val viewModel: ReaderViewModel = viewModel(
                    factory = viewModelFactory {
                        initializer { ReaderViewModel(container.repository, email, messageId) }
                    },
                )
                ReaderScreen(
                    viewModel = viewModel,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

@Composable
private fun NoxBottomBar(
    currentRoute: String?,
    onSelect: (String) -> Unit,
) {
    Surface(color = NoxSurface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(color = NoxBorder, thickness = 1.dp)
            Row(
                modifier = Modifier.fillMaxWidth().height(66.dp).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TABS.forEach { tab ->
                    val selected = currentRoute == tab.route
                    val tint = if (selected) NoxPrimary else NoxTextSecondary
                    Surface(
                        onClick = { if (!selected) onSelect(tab.route) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics { this.selected = selected },
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Transparent,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(52.dp)
                                    .height(30.dp)
                                    .background(
                                        if (selected) NoxPrimarySoft else Color.Transparent,
                                        RoundedCornerShape(50),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                            Box(Modifier.height(4.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    letterSpacing = 0.2.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                ),
                                color = tint,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Helper used by tests and previews to check whether the bottom bar is shown for a route. */
internal fun shouldShowBottomBar(route: String?): Boolean = Routes.isTab(route)
