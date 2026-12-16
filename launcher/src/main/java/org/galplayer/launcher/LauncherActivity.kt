package org.galplayer.launcher

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import org.galplayer.launcher.artwork.ImageCodec
import org.galplayer.launcher.model.GameEntry
import org.galplayer.launcher.model.ScanMode
import org.galplayer.launcher.ui.LauncherApp

class LauncherActivity : ComponentActivity() {
    private val viewModel: LauncherViewModel by viewModels()
    private var scanMode = ScanMode.RECURSIVE
    private var coverGameId: String? = null
    private var pendingLaunchId: String? = null

    private val openTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.onSuccess { viewModel.scanFolder(uri.toString(), scanMode) }
                .onFailure { viewModel.showMessage("目录授权无法持久化，请重新选择并允许访问") }
        }
    }
    private val openCover = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val game = coverGameId?.let(viewModel::gameById)
        if (uri != null && game != null) {
            viewModel.importCover(game, uri)
        }
        coverGameId = null
    }
    private val createDiagnostics = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.exportDiagnostics(uri)
    }
    private val openFont = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importFont(uri)
    }
    private val legacyStoragePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        finishStorageRequest()
    }
    private val storageSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finishStorageRequest()
    }

    private fun finishStorageRequest() {
        val game = pendingLaunchId?.let(viewModel::gameById)
        pendingLaunchId = null
        if (!viewModel.hasStorageAccess(game?.settings?.gameFolderSaves != false)) {
            viewModel.showMessage("未授予所需的文件访问权限")
        } else if (game != null) {
            viewModel.launchGame(game)
        } else {
            viewModel.showMessage("文件访问权限已授予")
        }
    }

    private fun requestStorageAccess(game: GameEntry?) {
        pendingLaunchId = game?.id
        val write = game?.settings?.gameFolderSaves != false
        if (viewModel.hasStorageAccess(write)) {
            finishStorageRequest()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { storageSettings.launch(viewModel.storagePermissionIntent()) }.onFailure {
                pendingLaunchId = null
                viewModel.showMessage("无法打开文件访问设置")
            }
        } else {
            legacyStoragePermission.launch(if (write) Manifest.permission.WRITE_EXTERNAL_STORAGE else Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("scanMode", scanMode.name)
        outState.putString("coverGameId", coverGameId)
        outState.putString("pendingLaunchId", pendingLaunchId)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scanMode = ScanMode.entries.firstOrNull { it.name == savedInstanceState?.getString("scanMode") } ?: ScanMode.RECURSIVE
        coverGameId = savedInstanceState?.getString("coverGameId")
        pendingLaunchId = savedInstanceState?.getString("pendingLaunchId")
        enableEdgeToEdge()
        setContent {
            LauncherApp(
                viewModel = viewModel,
                onChooseDirectory = { mode ->
                    scanMode = mode
                    openTree.launch(null)
                },
                onChooseCover = { game ->
                    coverGameId = game.id
                    openCover.launch(arrayOf("image/*"))
                },
                onExportDiagnostics = { createDiagnostics.launch("Shiori-diagnostics.zip") },
                onImportFont = { openFont.launch(arrayOf("application/octet-stream", "font/*")) },
                onRequestStorageAccess = ::requestStorageAccess,
            )
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ImageCodec.invalidate()
    }

    override fun onResume() {
        super.onResume()
        viewModel.reloadTranslation()
        viewModel.refresh(refreshAutomaticCovers = false)
    }
}
