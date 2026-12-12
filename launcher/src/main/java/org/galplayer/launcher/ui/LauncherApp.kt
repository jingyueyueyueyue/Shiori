package org.galplayer.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.galplayer.launcher.LauncherViewModel
import org.galplayer.launcher.model.GameEntry
import org.galplayer.launcher.model.ScanMode

@Composable
fun LauncherApp(
    viewModel: LauncherViewModel,
    onChooseDirectory: (ScanMode) -> Unit,
    onChooseCover: (GameEntry) -> Unit,
    onExportDiagnostics: () -> Unit,
    onRequestStorageAccess: (GameEntry?) -> Unit,
    onImportFont: () -> Unit,
) {
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val translation by viewModel.translation.collectAsStateWithLifecycle()
    val coverSearch by viewModel.coverSearch.collectAsStateWithLifecycle()
    val singleMissing by viewModel.singleGameMissing.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = rememberSaveableStateHolder()
    var managedGameId by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(selectedTab != 0) { selectedTab = 0 }
    val snackbar = remember { SnackbarHostState() }
    val window = windowSize()
    val rail = !snapshot.settings.alwaysBottomNavigation &&
        (window.width >= 840.dp || (window.width >= 600.dp && window.width > window.height))
    val managedGame = snapshot.games.firstOrNull { it.id == managedGameId }

    LaunchedEffect(snapshot.message) {
        snapshot.message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    LauncherTheme(snapshot.settings.themeMode, snapshot.settings.themePalette) {
        val view = LocalView.current
        val light = MaterialTheme.colorScheme.background.luminance() > .5f
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            val bars = WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = light
            bars.isAppearanceLightNavigationBars = light
        }
        // Both navigations share one set of item colours so the selected tab
        // reads the same on the rail and on the bottom bar. The default
        // indicator is derived from `secondary`, which is an unrelated hue for
        // most palettes; `primaryContainer` keeps the selection on-theme.
        val navItemColors = NavigationRailItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val barItemColors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AmbientBackground {
            Row(Modifier.fillMaxSize()) {
                if (rail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding().padding(Space.md)
                            .width(if (window.width < 840.dp) 76.dp else 92.dp).clip(RoundedCornerShape(Radius.pill)),
                        windowInsets = WindowInsets(0),
                        containerColor = ShioriTones.card,
                    ) {
                        NavigationRailItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            modifier = Modifier.height(76.dp),
                            icon = { Icon(Icons.Rounded.SportsEsports, "游戏库", Modifier.size(30.dp)) },
                            label = { Text("游戏库", style = MaterialTheme.typography.bodyMedium) },
                            colors = navItemColors,
                        )
                        NavigationRailItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            modifier = Modifier.height(76.dp),
                            icon = { Icon(Icons.Rounded.Settings, "设置", Modifier.size(30.dp)) },
                            label = { Text("设置", style = MaterialTheme.typography.bodyMedium) },
                            colors = navItemColors,
                        )
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbar) },
                    bottomBar = {
                        if (!rail) {
                            NavigationBar(
                                modifier = Modifier.navigationBarsPadding()
                                    .padding(horizontal = if (window.width < 400.dp) Space.lg else 48.dp, vertical = Space.md)
                                    .height(if (window.height < 440.dp) 60.dp else 72.dp).clip(RoundedCornerShape(Radius.pill)),
                                windowInsets = WindowInsets(0),
                                containerColor = ShioriTones.card,
                                tonalElevation = 0.dp,
                            ) {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = { Icon(Icons.Rounded.SportsEsports, "游戏库") },
                                    label = { Text("游戏库") },
                                    colors = barItemColors,
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = { Icon(Icons.Rounded.Settings, "设置") },
                                    label = { Text("设置") },
                                    colors = barItemColors,
                                )
                            }
                        }
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                        tabs.SaveableStateProvider(selectedTab) {
                            when (selectedTab) {
                                0 -> LibraryScreen(snapshot, viewModel, onChooseDirectory,
                                    onManageGame = { managedGameId = it.id }, onRequestStorageAccess = onRequestStorageAccess)
                                else -> SettingsScreen(snapshot, translation, viewModel, { onRequestStorageAccess(null) },
                                    onExportDiagnostics, onImportFont = onImportFont)
                            }
                        }
                    }
                }
            }
        }
        managedGame?.let { game ->
            GameManagement(game, snapshot, viewModel, onChooseCover, { onRequestStorageAccess(null) },
                onDismiss = { viewModel.dismissMigration(); managedGameId = null })
        }
        if (coverSearch.gameId != null) {
            CoverSearchDialog(coverSearch, snapshot.settings.adultProtection, viewModel)
        }
        singleMissing?.let { uri ->
            AlertDialog(
                onDismissRequest = viewModel::consumeSingleGameMissing,
                title = { Text("当前文件夹未检测到游戏") },
                text = { Text("可以改为扫描此文件夹的子目录，无需重新选择。") },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.consumeSingleGameMissing()
                        viewModel.scanFolder(uri, ScanMode.RECURSIVE)
                    }) { Text("扫描子文件夹") }
                },
                dismissButton = { TextButton(onClick = viewModel::consumeSingleGameMissing) { Text("取消") } },
            )
        }
    }
}
