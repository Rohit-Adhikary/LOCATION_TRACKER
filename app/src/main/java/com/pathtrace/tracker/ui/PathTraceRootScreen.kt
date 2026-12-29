package com.pathtrace.tracker.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pathtrace.tracker.R

@Composable
fun PathTraceRootScreen(viewModel: MainViewModel) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val updater by viewModel.updaterState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    val iconRes = when (tab) {
                        AppTab.MAP -> R.drawable.ic_nav_map
                        AppTab.INSIGHTS -> R.drawable.ic_nav_insights
                        AppTab.HISTORY -> R.drawable.ic_nav_history
                        AppTab.SETTINGS -> R.drawable.ic_nav_settings
                    }
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        icon = {
                            if (tab == AppTab.SETTINGS && updater.availableUpdate != null) {
                                BadgedBox(badge = { Badge() }) {
                                    Icon(painter = painterResource(iconRes), contentDescription = tab.label)
                                }
                            } else {
                                Icon(painter = painterResource(iconRes), contentDescription = tab.label)
                            }
                        },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            when (selectedTab) {
                AppTab.MAP -> MapTabScreen(viewModel = viewModel)
                AppTab.INSIGHTS -> InsightsTabScreen(viewModel = viewModel)
                AppTab.HISTORY -> HistoryTabScreen(viewModel = viewModel)
                AppTab.SETTINGS -> SettingsTabScreen(viewModel = viewModel)
            }
        }
    }
}
