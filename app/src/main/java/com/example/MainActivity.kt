package com.example

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.documentfile.provider.DocumentFile
import com.example.ui.BrowserScreen
import com.example.ui.LocalTvViewModel
import com.example.ui.components.ConfirmAddFolderDialog
import com.example.ui.player.PlayerScreen
import com.example.ui.theme.LocalTvTheme

class MainActivity : ComponentActivity() {

    private val viewModel: LocalTvViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        handleIncomingVideoIntent(intent)

        setContent {
            LocalTvTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                var pendingSafUri by remember { mutableStateOf<Uri?>(null) }
                var pendingExportIncludeCreds by remember { mutableStateOf(false) }

                // 零权限添加本地文件夹 / U 盘（SAF 持久化授权）
                val folderPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree(),
                ) { uri: Uri? ->
                    if (uri != null) {
                        pendingSafUri = uri
                    }
                }

                // 零权限选择单个视频
                val videoPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickVisualMedia(),
                ) { uri: Uri? ->
                    if (uri != null) {
                        viewModel.playSingleUri(uri)
                    }
                }

                // 零权限导出设置 JSON（若电视缺少系统文件保存器则自动回退到应用私有目录）
                val exportSettingsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/json"),
                ) { uri: Uri? ->
                    if (uri != null) {
                        viewModel.exportSettingsToUri(uri, pendingExportIncludeCreds)
                    }
                }

                // 零权限导入设置 JSON
                val importSettingsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri: Uri? ->
                    if (uri != null) {
                        viewModel.importSettingsFromUri(uri)
                    }
                }

                // 零权限导出已扫码登录网盘 JSON
                val exportCloudLoginsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/json"),
                ) { uri: Uri? ->
                    if (uri != null) {
                        viewModel.exportCloudLoginsToUri(uri)
                    }
                }

                // 零权限导入网盘登录 JSON（仅追加，不覆盖现有网盘）
                val importCloudLoginsLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument(),
                ) { uri: Uri? ->
                    if (uri != null) {
                        viewModel.importCloudLoginsFromUri(uri)
                    }
                }

                val session = state.activePlayerSession
                if (session != null) {
                    PlayerScreen(
                        session = session,
                        settings = state.settings,
                        repository = viewModel.repository,
                        thumbEngine = viewModel.thumbEngine,
                        progressMap = state.progressMap,
                        onUpdateSettings = viewModel::updateSettings,
                        onSaveProgress = viewModel::onProgressSaved,
                        onThumbSnapshotSaved = viewModel::onThumbSnapshotSaved,
                        onExit = viewModel::closePlayer,
                    )
                } else {
                    BrowserScreen(
                        state = state,
                        repository = viewModel.repository,
                        thumbEngine = viewModel.thumbEngine,
                        onAddFolder = {
                            runCatching { folderPicker.launch(null) }
                                .onFailure {
                                    viewModel.showToast("当前电视未内置文件夹选择器，可直接放入应用内置视频目录或挂载 WebDAV")
                                }
                        },
                        onOpenStorageAccount = viewModel::openStorageAccount,
                        onSaveStorageAccount = { acc, autoSubs ->
                            viewModel.saveStorageAccount(acc, openAfterSave = false, autoAddSubfolders = autoSubs)
                        },
                        onDeleteStorageAccount = viewModel::deleteStorageAccount,
                        onTestStorageAccount = viewModel::testStorageAccount,
                        onPinFolder = viewModel::pinFolderSource,
                        onPickVideo = {
                            runCatching {
                                videoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            }.onFailure {
                                viewModel.showToast("当前电视未提供系统视频选择器")
                            }
                        },
                        onOpenSource = viewModel::openRootSource,
                        onRemoveSource = viewModel::removeSafFolder,
                        onOpenDirectory = viewModel::openDirectory,
                        onPlayEntry = viewModel::playEntry,
                        onPlayContinue = viewModel::playFromContinueWatching,
                        onRemoveContinue = viewModel::removeContinueWatching,
                        onNavigateBreadcrumb = viewModel::navigateToBreadcrumb,
                        onNavigateUp = viewModel::navigateUp,
                        onSearchActiveChange = viewModel::updateSearchActive,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onToggleViewMode = viewModel::toggleViewMode,
                        onSetShowSortDialog = viewModel::setShowSortDialog,
                        onSelectSortMode = viewModel::setSortMode,
                        onRefreshThumbs = viewModel::refreshThumbnails,
                        onRefreshFolderCovers = { viewModel.refreshAllFolderCovers(showProgressToast = true) },
                        onRefreshSingleFolderCover = viewModel::refreshFolderCover,
                        onRefreshSingleThumb = viewModel::refreshSingleThumb,
                        onOpenContextMenu = viewModel::openContextMenu,
                        onDismissContextMenu = viewModel::dismissContextMenu,
                        onOpenKeyframePreview = viewModel::openKeyframePreview,
                        onDismissKeyframePreview = viewModel::dismissKeyframePreview,
                        onSetShowSettings = viewModel::setShowSettings,
                        onUpdateSettings = viewModel::updateSettings,
                        onClearCache = viewModel::clearThumbnailCache,
                        onExportSettings = { includeCreds ->
                            pendingExportIncludeCreds = includeCreds
                            runCatching {
                                exportSettingsLauncher.launch(viewModel.buildBackupFileName())
                            }.onFailure {
                                viewModel.exportSettingsToAppStorage(includeCreds)
                            }
                        },
                        onImportSettings = {
                            runCatching {
                                importSettingsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }.onFailure {
                                viewModel.showToast("当前电视未内置文件选择器，无法浏览导入备份")
                            }
                        },
                        onExportCloudLogins = {
                            if (viewModel.countQrLoggedInCloudAccounts() <= 0) {
                                viewModel.showToast("暂无可导出的已扫码登录网盘账号")
                            } else {
                                runCatching {
                                    exportCloudLoginsLauncher.launch(viewModel.buildCloudLoginsFileName())
                                }.onFailure {
                                    viewModel.exportCloudLoginsToAppStorage()
                                }
                            }
                        },
                        onImportCloudLogins = {
                            runCatching {
                                importCloudLoginsLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }.onFailure {
                                viewModel.showToast("当前电视未内置文件选择器，无法浏览导入网盘登录信息")
                            }
                        },
                        onConfirmCloudLoginsImport = viewModel::confirmPendingCloudLoginsImport,
                        onDismissCloudLoginsImport = viewModel::dismissPendingCloudLoginsImport,
                        onConsumeToast = viewModel::consumeToast,
                    )

                    pendingSafUri?.let { uri ->
                        val folderName = remember(uri) {
                            runCatching {
                                DocumentFile.fromTreeUri(this@MainActivity, uri)?.name?.takeIf { it.isNotBlank() }
                            }.getOrNull()
                                ?: uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
                                ?: "本地视频"
                        }
                        ConfirmAddFolderDialog(
                            folderName = folderName,
                            onConfirm = { autoSubs ->
                                pendingSafUri = null
                                viewModel.addSafFolder(uri, autoAddSubfolders = autoSubs)
                            },
                            onDismiss = { pendingSafUri = null },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingVideoIntent(intent)
    }

    private fun handleIncomingVideoIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                viewModel.playSingleUri(uri)
            }
        }
    }
}
