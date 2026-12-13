package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.ui.editor.EditorScreen
import com.example.ui.files.FileManagerScreen
import com.example.ui.history.HistorySettingsScreen
import com.example.ui.research.ResearchScreen
import com.example.ui.theme.CodeForgeTheme
import com.example.viewmodel.CodeForgeViewModel
import com.example.viewmodel.MainTab

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            CodeForgeApp()
        }
    }
}

private data class NavDestination(
    val tab: MainTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

@Composable
fun CodeForgeApp(viewModel: CodeForgeViewModel = viewModel()) {
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val recentRuns by viewModel.recentRuns.collectAsStateWithLifecycle()
    val savedReports by viewModel.savedReports.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val researchState by viewModel.researchState.collectAsStateWithLifecycle()

    if (activeTab != MainTab.EDITOR) {
        BackHandler {
            viewModel.selectTab(MainTab.EDITOR)
        }
    }

    val destinations = listOf(
        NavDestination(MainTab.EDITOR, "Editor", Icons.Rounded.Code, Icons.Outlined.Code, "nav_editor"),
        NavDestination(MainTab.FILES, "Files", Icons.Rounded.Folder, Icons.Outlined.Folder, "nav_files"),
        NavDestination(MainTab.RESEARCH, "Research", Icons.Rounded.TravelExplore, Icons.Rounded.TravelExplore, "nav_research"),
        NavDestination(MainTab.HISTORY, "Setup", Icons.Rounded.Tune, Icons.Outlined.Tune, "nav_history"),
    )

    CodeForgeTheme(themeMode = preferences.themeMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            destinations.forEach { dest ->
                                val selected = activeTab == dest.tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label,
                                        )
                                    },
                                    label = { Text(dest.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag(dest.testTag),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight(),
                        ) {
                            destinations.forEach { dest ->
                                val selected = activeTab == dest.tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label,
                                        )
                                    },
                                    label = { Text(dest.label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.testTag(dest.testTag),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (activeTab) {
                            MainTab.EDITOR -> EditorScreen(
                                state = editorState,
                                preferences = preferences,
                                onCodeChanged = viewModel::onCodeChanged,
                                onStdinChanged = viewModel::onStdinChanged,
                                onRunClick = viewModel::runCode,
                                onStopClick = viewModel::stopExecution,
                                onSaveClick = viewModel::saveCurrentFile,
                                onRenameFile = viewModel::renameActiveFile,
                                onLanguageSelected = viewModel::switchLanguage,
                                onUndo = viewModel::undo,
                                onRedo = viewModel::redo,
                                onSelectOutputTab = viewModel::selectOutputTab,
                                onToggleOutput = viewModel::toggleOutputExpanded,
                                onClearConsole = viewModel::clearConsole,
                                onDismissBanner = viewModel::clearStatusBanner,
                            )

                            MainTab.FILES -> FileManagerScreen(
                                folders = folders,
                                files = files,
                                activeFileId = editorState.activeFile?.id,
                                onOpenFile = { viewModel.loadFileIntoEditor(it, switchTab = true) },
                                onCreateFolder = { viewModel.createFolder(it) },
                                onRenameFolder = viewModel::renameFolder,
                                onDeleteFolder = viewModel::deleteFolder,
                                onCreateFile = { name, lang, folderId -> viewModel.createNewFile(name, lang, folderId) },
                                onRenameFile = viewModel::renameFile,
                                onMoveFile = viewModel::moveFileToFolder,
                                onDuplicateFile = viewModel::duplicateFile,
                                onDeleteFile = viewModel::deleteFile,
                                onCloneTemplate = viewModel::cloneTemplate,
                            )

                            MainTab.RESEARCH -> ResearchScreen(
                                uiState = researchState,
                                activeFileName = editorState.fileName,
                                savedReports = savedReports,
                                onStartResearch = viewModel::startResearch,
                                onCancelResearch = viewModel::cancelResearch,
                                onResetToIdle = viewModel::resetResearchToIdle,
                                onOpenSavedReport = viewModel::openSavedReport,
                                onDeleteSavedReport = viewModel::deleteSavedReport,
                                onOpenCodeInEditor = viewModel::openCodeFromResearch,
                            )

                            MainTab.HISTORY -> HistorySettingsScreen(
                                recentRuns = recentRuns,
                                preferences = preferences,
                                onLoadRunSnapshot = viewModel::loadRunSnapshot,
                                onClearRunHistory = viewModel::clearRunHistory,
                                onFontSizeChange = viewModel::setFontSize,
                                onTabWidthChange = viewModel::setTabWidth,
                                onShowLineNumbersChange = viewModel::setShowLineNumbers,
                                onWordWrapChange = viewModel::setWordWrap,
                                onThemeModeChange = viewModel::setThemeMode,
                            )
                        }
                    }
                }
            }
        }
    }
}
