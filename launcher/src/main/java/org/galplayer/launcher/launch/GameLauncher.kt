package org.galplayer.launcher.launch

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import io.entisgls.launcher.sdl.EntisGameActivity
import org.catsystem2.player.PlayerEngineActivity
import org.galplayer.launcher.data.LauncherStore
import org.galplayer.launcher.data.SaveLocations
import org.galplayer.launcher.data.GameIdentity
import org.galplayer.launcher.model.EngineType
import org.galplayer.launcher.model.GameEntry
import org.galplayer.launcher.model.GlobalSettings
import org.galplayer.launcher.model.LaunchOutcome
import org.galplayer.launcher.model.TextMode
import org.galplayer.launcher.model.ThemeMode
import org.galplayer.launcher.ui.launcherColors
import org.majiro.player.GameActivity
import java.io.File

class GameLauncher(private val context: Context, private val store: LauncherStore) {
    private val appContext = context.applicationContext

    fun hasStorageAccess(write: Boolean = false): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        val permission = if (write) Manifest.permission.WRITE_EXTERNAL_STORAGE else Manifest.permission.READ_EXTERNAL_STORAGE
        appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    fun storagePermissionIntent(): Intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${appContext.packageName}"))
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${appContext.packageName}"))
    }

    fun launch(game: GameEntry, settings: GlobalSettings): LaunchOutcome {
        if (!game.available) return LaunchOutcome.Failed("游戏目录当前不可达，请刷新扫描或重新授权")
        return try {
            val textMode = if (game.settings.textMode == TextMode.FOLLOW_GLOBAL) settings.textMode else game.settings.textMode
            val isolated = game.settings.isolated && (settings.advanced || org.galplayer.launcher.BuildConfig.DEBUG)
            if (game.engine == EngineType.ENTISGLS && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return LaunchOutcome.Failed("EntisGLS 需要 Android 10 或更高版本")
            }
            val external = game.settings.gameFolderSaves && !isolated
            if (external && !hasStorageAccess(write = true)) return LaunchOutcome.StoragePermissionRequired
            val intent = when (game.engine) {
                EngineType.ENTISGLS -> entisIntent(game, external, isolated)
                EngineType.MAJIRO -> majiroIntent(game, settings, textMode, isolated)
                EngineType.CATSYSTEM2 -> cs2Intent(game, textMode, isolated) ?: return LaunchOutcome.StoragePermissionRequired
            }
            if (!isolated && game.engine != EngineType.ENTISGLS) {
                val internal = internalSaves(game)
                if (game.engine == EngineType.MAJIRO && hasStorageAccess() &&
                    (external || internal.list()?.any { it.endsWith(".sav", true) } == true)) {
                    intent.putExtra("majiro_pc_game", resolveLocalDirectory(game.treeUri, game.documentId).absolutePath)
                }
                if (external || File(internal, ".shiori-transfer").exists()) {
                    val locations = if (external) saveLocations(game) else SaveLocations(internal, internal, game.engine)
                    locations.recoverSelected(external)
                    if (external) {
                        val directory = locations.external
                        require(directory.isDirectory || directory.mkdirs()) { "无法创建游戏存档目录" }
                        require(directory.canWrite()) { "游戏存档目录不可写，请检查存储权限" }
                        if (game.engine == EngineType.CATSYSTEM2) {
                            intent.putExtra(PlayerEngineActivity.EXTRA_SAVES_PATH, directory.absolutePath)
                        } else {
                            intent.putExtra("majiro_save_base", directory.absolutePath)
                        }
                    }
                }
            }
            intent.putExtra("save_location", when {
                isolated -> "隔离存档"
                external -> "游戏文件夹"
                else -> "应用内部"
            })
            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> appContext.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            val colors = launcherColors(dark, settings.themePalette)
            intent.putExtra("control_colors", intArrayOf(
                colors.surface.toArgb(), colors.surfaceVariant.toArgb(), colors.onSurface.toArgb(),
                colors.primary.toArgb(), colors.onPrimary.toArgb(),
            ))
            intent.putExtra("override_touch_keys", game.settings.touchKeys ?: settings.touchKeys)
            intent.putExtra(PlayerEngineActivity.EXTRA_HUD_ENABLED, game.settings.hudEnabled ?: settings.performanceHud)
            appContext.startActivity(intent)
            store.updateGame(game.id) { it.copy(lastPlayed = System.currentTimeMillis(), available = true) }
            LaunchOutcome.Dispatched
        } catch (error: Exception) {
            LaunchOutcome.Failed(error.message ?: error.javaClass.simpleName)
        }
    }

    private fun internalSaves(game: GameEntry): File {
        require(game.id.matches(Regex("[0-9a-f]{64}"))) { "游戏标识无效" }
        if (game.engine == EngineType.CATSYSTEM2) return File(appContext.filesDir, "saves/${game.id}").canonicalFile
        // GameBridge retains the first standalone identity even after a parent tree is granted.
        val tree = Uri.parse(game.treeUri)
        val stable = GameIdentity.digest("${tree.authority}\n${game.documentId}").take(24)
        val roots = appContext.getSharedPreferences("game-save-roots", Context.MODE_MULTI_PROCESS)
        val recorded = roots.getString(stable, null)?.takeIf { it.matches(Regex("[a-f0-9]{24}")) }
        val games = File(appContext.filesDir, "games").canonicalFile
        if (recorded != null) return File(games, recorded)
        val original = if (android.provider.DocumentsContract.getTreeDocumentId(tree) == game.documentId)
            game.treeUri else "${game.treeUri}\n${game.documentId}"
        val candidate = GameIdentity.digest(original).take(24)
        return File(games, if (File(games, candidate).isDirectory) candidate else stable)
    }

    fun saveLocations(game: GameEntry): SaveLocations {
        require(game.engine != EngineType.ENTISGLS) { "EntisGLS 暂不支持存档迁移" }
        require(hasStorageAccess(write = true)) { "请先授予文件访问权限" }
        val root = resolveLocalDirectory(game.treeUri, game.documentId)
        val text = game.settings.textMode.takeUnless { it == TextMode.FOLLOW_GLOBAL } ?: store.settings.value.textMode
        val external = SaveLocations.gameDirectory(root, game.engine, text == TextMode.LOCAL)
        return SaveLocations(internalSaves(game), external, game.engine)
    }

    private fun entisIntent(game: GameEntry, external: Boolean, isolated: Boolean): Intent =
        Intent(appContext, EntisGameActivity::class.java).apply {
            putExtra("game_id", game.id)
            putExtra("isolated", isolated)
            if (external) {
                val directory = resolveLocalDirectory(game.treeUri, game.documentId)
                require(directory.canWrite()) { "游戏目录不可写，请切换到应用内部存档" }
                putExtra("game_path", directory.absolutePath)
            } else {
                data = Uri.parse(game.treeUri)
                putExtra("game_root", game.documentId)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun majiroIntent(game: GameEntry, settings: GlobalSettings, textMode: TextMode, isolated: Boolean): Intent =
        Intent(appContext, GameActivity::class.java).apply {
            putExtra("game_tree", game.treeUri)
            putExtra("game_root", game.documentId)
            putExtra("game_title", game.displayTitle)
            putExtra("override_text_mode", if (textMode == TextMode.FOLLOW_GLOBAL) TextMode.AUTO.id else textMode.id)
            putExtra("override_font_quality", if (game.settings.highQualityFont ?: settings.highQualityFont) 1 else 0)
            data = Uri.parse(game.treeUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (isolated) {
                putExtra("override_isolated", true)
                putExtra("diagnostic_save_namespace", "test-launcher-" + game.id.take(20))
            }
        }

    private fun cs2Intent(game: GameEntry, textMode: TextMode, isolated: Boolean): Intent? {
        if (!hasStorageAccess()) return null
        val gameDirectory = resolveLocalDirectory(game.treeUri, game.documentId)
        val saves = File(appContext.filesDir, "saves/${game.id}")
        val language = when (textMode) {
            TextMode.AUTO, TextMode.FOLLOW_GLOBAL -> 0
            TextMode.LOCAL -> 2
            TextMode.ORIGINAL, TextMode.ONLINE -> 1
        }
        return Intent(appContext, org.catsystem2.player.PlayerActivity::class.java).apply {
            putExtra(PlayerEngineActivity.EXTRA_GAME_PATH, gameDirectory.absolutePath)
            putExtra(PlayerEngineActivity.EXTRA_SAVES_PATH, saves.absolutePath)
            putExtra(PlayerEngineActivity.EXTRA_GAME_TITLE, game.displayTitle)
            putExtra(PlayerEngineActivity.EXTRA_LANGUAGE, language)
            putExtra(PlayerEngineActivity.EXTRA_ISOLATED, isolated)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun resolveLocalDirectory(treeText: String, documentId: String): File {
        val tree = Uri.parse(treeText)
        require(tree.authority == EXTERNAL_STORAGE_AUTHORITY) { "此模式需要本地存储目录，不支持当前文档提供器" }
        val separator = documentId.indexOf(':')
        require(separator > 0) { "无效的游戏目录标识" }
        val volumeId = documentId.substring(0, separator)
        val volume = if (volumeId.equals("primary", true)) {
            Environment.getExternalStorageDirectory()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manager = appContext.getSystemService(StorageManager::class.java)
            manager.storageVolumes.firstOrNull { volumeId.equals(it.uuid, true) }?.directory
                ?: File("/storage/$volumeId")
        } else {
            File("/storage/$volumeId")
        }
        val root = volume.canonicalFile
        val directory = File(root, documentId.substring(separator + 1)).canonicalFile
        require(directory.toPath().startsWith(root.toPath())) { "游戏目录超出已授权存储卷" }
        require(directory.isDirectory && directory.canRead()) { "游戏目录不可读：${directory.absolutePath}" }
        return directory
    }

    private companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    }
}
