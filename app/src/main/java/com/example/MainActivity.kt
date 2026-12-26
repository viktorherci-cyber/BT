package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.BaranViewModel
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HistorySettingsScreen
import com.example.ui.screens.TestModeScreen
import com.example.ui.screens.ZoneConfigScreen
import com.example.ui.theme.AmberBright
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.BaranToolsTheme
import com.example.ui.theme.InkMuted
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianSurface

enum class BaranTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    DASHBOARD("dashboard", "Пульт", Icons.Rounded.Dashboard, Icons.Outlined.Dashboard, "nav_dashboard"),
    TEST_MODE("test_mode", "Тест", Icons.Rounded.Science, Icons.Outlined.Science, "nav_test_mode"),
    ZONE("zone_config", "Зона", Icons.Rounded.CropFree, Icons.Outlined.CropFree, "nav_zone"),
    HISTORY("history_settings", "Журнал", Icons.Rounded.History, Icons.Outlined.History, "nav_history")
}

class MainActivity : ComponentActivity() {

    private val viewModel: BaranViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BaranToolsTheme {
                BaranToolsApp(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }
}

@Composable
fun BaranToolsApp(viewModel: BaranViewModel) {
    val state by viewModel.sessionState.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(BaranTab.DASHBOARD) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    // Ensure hardware Back returns from secondary tabs to Dashboard
    BackHandler(enabled = currentTab != BaranTab.DASHBOARD) {
        currentTab = BaranTab.DASHBOARD
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = ObsidianBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = ObsidianSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        BaranTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = AmberBright,
                                    selectedTextColor = AmberBright,
                                    indicatorColor = AmberContainer,
                                    unselectedIconColor = InkMuted,
                                    unselectedTextColor = InkMuted
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = ObsidianSurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        BaranTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = AmberBright,
                                    selectedTextColor = AmberBright,
                                    indicatorColor = AmberContainer,
                                    unselectedIconColor = InkMuted,
                                    unselectedTextColor = InkMuted
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Crossfade(
                        targetState = currentTab,
                        label = "tab_crossfade",
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp)
                    ) { tab ->
                        when (tab) {
                            BaranTab.DASHBOARD -> DashboardScreen(
                                state = state,
                                permissions = permissions,
                                onToggleService = viewModel::toggleOverlayService,
                                onOpenOverlaySettings = viewModel::openOverlayPermissionSettings,
                                onOpenAccessibilitySettings = viewModel::openAccessibilitySettings,
                                onOpenKeyboardSettings = viewModel::openKeyboardSettings,
                                onShowKeyboardPicker = viewModel::showKeyboardPicker,
                                onNotificationsResult = { viewModel.refreshPermissions() },
                                onNavigateToTestMode = { currentTab = BaranTab.TEST_MODE },
                                onNavigateToZoneConfig = { currentTab = BaranTab.ZONE },
                                onOpenOnScreenZoneSelector = viewModel::openOnScreenZoneSelector,
                                onAcceptActive = { viewModel.acceptReport() },
                                onSkipActive = { viewModel.skipReport() },
                                onPrepareSp = viewModel::prepareAndConfirmSp,
                                onCopyCommand = viewModel::copyCommand
                            )
                            BaranTab.TEST_MODE -> TestModeScreen(
                                state = state,
                                onSendReportLine = viewModel::testReportLine,
                                onLoadBatch3 = viewModel::loadBatchSampleReports,
                                onAccept = viewModel::acceptReport,
                                onSkip = viewModel::skipReport,
                                onComplete = viewModel::completeActiveReport,
                                onConfirmAns = viewModel::confirmAnsSent,
                                onChatOpen = viewModel::simulateChatOpen,
                                onChatClose = viewModel::simulateChatClose,
                                onPrepareSp = viewModel::prepareAndConfirmSp,
                                onSlap = viewModel::triggerSlap,
                                onSpawn = viewModel::triggerSpawn,
                                onToggleCollapseP1 = viewModel::togglePanel1Collapsed,
                                onCycleSizeP1 = viewModel::cyclePanel1Size,
                                onMovePanel1 = viewModel::updatePanel1Placement,
                                onMovePanel2 = viewModel::updatePanel2Placement,
                                onDismissWarning = viewModel::dismissOverlapWarning,
                                onCopyCommand = viewModel::copyCommand,
                                onUpdateSettings = viewModel::updateSettings,
                                onClearQueue = viewModel::clearQueue,
                                onSelectPreset = viewModel::selectReplyPreset
                            )
                            BaranTab.ZONE -> ZoneConfigScreen(
                                state = state,
                                onOpenOnScreenZoneSelector = viewModel::openOnScreenZoneSelector,
                                onUpdateZone = viewModel::updateDetectionZone,
                                onUpdatePanel1 = viewModel::updatePanel1Placement,
                                onUpdatePanel2 = viewModel::updatePanel2Placement,
                                onUpdateSettings = viewModel::updateSettings,
                                onResetLayout = viewModel::resetLayout
                            )
                            BaranTab.HISTORY -> HistorySettingsScreen(
                                state = state,
                                history = history,
                                onUpdateSettings = viewModel::updateSettings,
                                onSelectPreset = viewModel::selectReplyPreset,
                                onAddPreset = viewModel::addReplyPreset,
                                onTogglePresetSpec = viewModel::toggleReplyPresetSpec,
                                onDeletePreset = viewModel::deleteReplyPreset,
                                onClearHistory = viewModel::clearHistory
                            )
                        }
                    }
                }
            }
        }
    }
}
