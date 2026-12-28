package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppScreen
import com.example.ui.MCForgeViewModel
import com.example.ui.components.DualWebViewController
import com.example.ui.screens.BrowserChromeScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.FolderSetupScreen
import com.example.ui.screens.MergerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MCForgeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#0B0B0F")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#0B0B0F")),
        )
        setContent {
            MCForgeTheme {
                MCForgeRootApp()
            }
        }
    }
}

@Composable
private fun MCForgeRootApp(
    viewModel: MCForgeViewModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val latestAdBlockEnabled by rememberUpdatedState(uiState.adBlockerEnabled)

    val mergerState by viewModel.mergerCoordinator.state.collectAsStateWithLifecycle()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onFolderSelected(treeUri)
        }
    }

    val multiPackPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val count = viewModel.mergerCoordinator.addPickedUris(uris)
            if (count > 0) {
                viewModel.emitSnackbar("Added $count pack${if (count == 1) "" else "s"} to Merger")
            }
        }
    }

    val openFolderPicker: () -> Unit = {
        runCatching {
            folderPickerLauncher.launch(null)
        }.onFailure {
            viewModel.emitSnackbar("No folder picker available on this device.")
        }
    }

    val openMultiPackPicker: () -> Unit = {
        runCatching {
            multiPackPickerLauncher.launch(arrayOf("*/*"))
        }.onFailure {
            viewModel.emitSnackbar("No file picker available on this device.")
        }
    }

    val webViewController = remember(context) {
        DualWebViewController(
            context = context,
            isAdBlockerEnabled = { latestAdBlockEnabled },
            onTabStateChange = { site, transform ->
                viewModel.updateTabState(site, transform)
            },
            onAdBlocked = { viewModel.onAdBlocked() },
            onHttpDownload = { url, disposition, mime, ua, referer ->
                viewModel.enqueueHttpDownload(url, disposition, mime, ua, referer)
            },
            onBlobDownload = { dataUrl, fileName, mime ->
                viewModel.saveBlobDownload(dataUrl, fileName, mime)
            },
            onMessage = { msg -> viewModel.emitSnackbar(msg) },
            initialUrlForSite = { site -> viewModel.getInitialUrl(site) },
            onUrlChanged = { site, url -> viewModel.onPageUrlChanged(site, url) },
        )
    }

    // Keep WebViews synced to the active site once folder setup is completed
    LaunchedEffect(uiState.isInitialized, uiState.needsFolderSetup, uiState.activeSite) {
        if (uiState.isInitialized && !uiState.needsFolderSetup) {
            webViewController.showSite(uiState.activeSite)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.navigationRequests.collect { (site, url) ->
            webViewController.loadUrl(site, url)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.clearWebViewSignal.collect {
            webViewController.clearCacheAndReload()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Lifecycle hygiene: pause/resume WebView timers and refresh Private DNS / SAF status on resume
    DisposableEffect(lifecycleOwner, webViewController) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    webViewController.onResume()
                    viewModel.onAppResumed()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    webViewController.onPause()
                    viewModel.onAppPaused()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webViewController.destroy()
        }
    }

    // Hierarchical system Back navigation
    BackHandler(enabled = uiState.currentScreen == AppScreen.MERGER) {
        if (mergerState.stage == com.example.merger.MergerStage.PREFLIGHT_WIZARD ||
            (mergerState.stage == com.example.merger.MergerStage.CONFIRM_NAME && !mergerState.isMerging)
        ) {
            viewModel.mergerCoordinator.navigateStepBack()
        } else {
            viewModel.exitMergerToHome()
        }
    }
    BackHandler(enabled = uiState.currentScreen != AppScreen.BROWSER && uiState.currentScreen != AppScreen.MERGER) {
        viewModel.openScreen(AppScreen.BROWSER)
    }
    BackHandler(
        enabled = uiState.currentScreen == AppScreen.BROWSER &&
            !uiState.needsFolderSetup &&
            uiState.activeTabState.canGoBack,
    ) {
        webViewController.goBack(uiState.activeSite)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (uiState.isInitialized && uiState.needsFolderSetup) {
            FolderSetupScreen(
                onChooseFolder = openFolderPicker,
            )
        } else if (uiState.isInitialized) {
            // Keep Browser mounted underneath overlays so WebViews never lose state or reload
            BrowserChromeScreen(
                state = uiState,
                webViewContainer = webViewController.container,
                onSelectSite = { viewModel.selectSite(it) },
                onOpenDownloads = { viewModel.openScreen(AppScreen.DOWNLOADS) },
                onOpenMerger = { viewModel.openMerger() },
                onOpenSettings = { viewModel.openScreen(AppScreen.SETTINGS) },
                onRefreshOrStop = {
                    if (uiState.activeTabState.isLoading) {
                        webViewController.stopLoading(uiState.activeSite)
                    } else {
                        webViewController.reload(uiState.activeSite)
                    }
                },
                onRegrantFolder = openFolderPicker,
            )

            AnimatedVisibility(
                visible = uiState.currentScreen == AppScreen.DOWNLOADS,
                enter = slideInHorizontally(
                    initialOffsetX = { it / 3 },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                ) + fadeIn(),
                exit = slideOutHorizontally(
                    targetOffsetX = { it / 3 },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                ) + fadeOut(),
            ) {
                DownloadsScreen(
                    state = uiState,
                    onBack = { viewModel.openScreen(AppScreen.BROWSER) },
                    onRefresh = { viewModel.refreshDownloadedFiles() },
                    onOpenMinecraft = { viewModel.openWithMinecraft(it) },
                    onOpenFileManager = { viewModel.openWithFileManager(it) },
                    onRequestDelete = { viewModel.requestDeleteFile(it) },
                    onConfirmDelete = { viewModel.confirmDeleteFile() },
                    onDismissDelete = { viewModel.requestDeleteFile(null) },
                    onChangeFolder = openFolderPicker,
                    onSelectSection = { viewModel.selectDownloadSection(it) },
                    onOpenMerger = { viewModel.openMerger() },
                )
            }

            AnimatedVisibility(
                visible = uiState.currentScreen == AppScreen.SETTINGS,
                enter = slideInHorizontally(
                    initialOffsetX = { it / 3 },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                ) + fadeIn(),
                exit = slideOutHorizontally(
                    targetOffsetX = { it / 3 },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                ) + fadeOut(),
            ) {
                SettingsScreen(
                    state = uiState,
                    onBack = { viewModel.openScreen(AppScreen.BROWSER) },
                    onChangeFolder = openFolderPicker,
                    onToggleAdBlocker = { viewModel.setAdBlockerEnabled(it) },
                    onDnsCopied = { viewModel.notifyDnsCopied() },
                    onOpenDnsSettings = { viewModel.openPrivateDnsSettings() },
                    onRequestClearCache = { viewModel.setClearCacheDialogVisible(true) },
                    onConfirmClearCache = { viewModel.confirmClearCache() },
                    onDismissClearCache = { viewModel.setClearCacheDialogVisible(false) },
                )
            }

            AnimatedVisibility(
                visible = uiState.currentScreen == AppScreen.MERGER,
                enter = slideInHorizontally(
                    initialOffsetX = { it / 3 },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                ) + fadeIn(),
                exit = slideOutHorizontally(
                    targetOffsetX = { it / 3 },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                ) + fadeOut(),
            ) {
                MergerScreen(
                    state = mergerState,
                    savedDownloads = uiState.downloadedFiles,
                    folderDisplayName = uiState.folderInfo?.displayName,
                    onExitToHome = { viewModel.exitMergerToHome() },
                    onPickFromStorage = openMultiPackPicker,
                    onShowDownloadsPicker = { viewModel.mergerCoordinator.setSavedDownloadsPickerVisible(it) },
                    onAddSavedDownloads = { files ->
                        val added = viewModel.mergerCoordinator.addSavedDownloads(files)
                        if (added > 0) {
                            viewModel.emitSnackbar("Added $added pack${if (added == 1) "" else "s"} from Downloads")
                        }
                    },
                    onRemovePack = { viewModel.mergerCoordinator.removePack(it) },
                    onMovePack = { id, delta -> viewModel.mergerCoordinator.movePack(id, delta) },
                    onStartScan = { viewModel.mergerCoordinator.startPreflightScan() },
                    onToggleMakeCompatible = { viewModel.mergerCoordinator.setMakeCompatibleEnabled(it) },
                    onTogglePlannedFix = { viewModel.mergerCoordinator.togglePlannedFix(it) },
                    onEnableAllFixes = { viewModel.mergerCoordinator.enableAllAutoFixes() },
                    onTogglePackOption = { id, option -> viewModel.mergerCoordinator.togglePackOptionLayer(id, option) },
                    onApplySmartLayerPreset = { preset -> viewModel.mergerCoordinator.applySmartLayerPreset(preset) },
                    onSelectEngineVersion = { viewModel.mergerCoordinator.setTargetEngineVersion(it) },
                    onSelectScriptResolution = { viewModel.mergerCoordinator.setScriptResolution(it) },
                    onApplyBulkStrategy = { viewModel.mergerCoordinator.applyGlobalConflictAction(it) },
                    onApplySmartPreset = { viewModel.mergerCoordinator.applySmartPreset(it) },
                    onApplySmartOrder = { viewModel.mergerCoordinator.applySmartPackOrder(it) },
                    onSetFileResolution = { id, res -> viewModel.mergerCoordinator.setFileConflictResolution(id, res) },
                    onSetIdResolution = { id, res -> viewModel.mergerCoordinator.setIdConflictResolution(id, res) },
                    onBackStep = { viewModel.mergerCoordinator.navigateStepBack() },
                    onProceedConfirm = { viewModel.mergerCoordinator.proceedToConfirmName() },
                    onOutputFileNameChange = { viewModel.mergerCoordinator.updateOutputFileName(it) },
                    onConfirmAndMerge = { viewModel.executeMerge() },
                    onOpenMinecraft = { viewModel.openMergedWithMinecraft(it) },
                    onViewInDownloads = { viewModel.openScreen(AppScreen.DOWNLOADS) },
                    onStartNewMerge = { viewModel.mergerCoordinator.startNewMerge() },
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(14.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                actionColor = MaterialTheme.colorScheme.secondary,
            )
        }
    }
}
