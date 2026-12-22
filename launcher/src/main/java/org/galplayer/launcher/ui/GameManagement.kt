package org.galplayer.launcher.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.galplayer.launcher.scan.patchStatus
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.galplayer.launcher.BuildConfig
import org.galplayer.launcher.LauncherViewModel
import org.galplayer.launcher.model.EngineType
import org.galplayer.launcher.model.GameEntry
import org.galplayer.launcher.model.LibrarySnapshot
import org.galplayer.launcher.model.TextMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameManagement(
    game: GameEntry,
    snapshot: LibrarySnapshot,
    viewModel: LauncherViewModel,
    onChooseCover: (GameEntry) -> Unit,
    requestStorage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val expanded = windowSize().width >= 840.dp
    val content: @Composable ColumnScope.() -> Unit = {
        GameManagementContent(game, snapshot, viewModel, onChooseCover, requestStorage, onDismiss)
    }
    if (expanded) {
        AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = {},
            modifier = Modifier.widthIn(max = 560.dp),
            text = { Column(Modifier.verticalScroll(rememberScrollState()), content = content) },
        )
    } else {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(
                Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Space.lg),
                content = content,
            )
        }
    }
}

@Composable
private fun GameManagementContent(
    game: GameEntry,
    snapshot: LibrarySnapshot,
    viewModel: LauncherViewModel,
    onChooseCover: (GameEntry) -> Unit,
    requestStorage: () -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(game.id) { mutableStateOf(game.displayTitle) }
    var textMode by remember(game.id) { mutableStateOf(game.settings.textMode) }
    var engine by remember(game.id) { mutableStateOf(game.settings.engineOverride) }
    var touchKeys by remember(game.id) { mutableStateOf(game.settings.touchKeys) }
    var fontQuality by remember(game.id) { mutableStateOf(game.settings.highQualityFont) }
    var hud by remember(game.id) { mutableStateOf(game.settings.hudEnabled) }
    var isolated by remember(game.id) { mutableStateOf(game.settings.isolated) }
    var favorite by remember(game.id) { mutableStateOf(game.settings.favorite) }
    var gameFolderSaves by remember(game.id) { mutableStateOf(game.settings.gameFolderSaves) }
    val effectiveEngine = engine ?: game.detectedEngine
    var removeConfirm by remember { mutableStateOf(false) }

    // Header: artwork, then a title block whose levels are title → badge →
    // last-played, instead of three equally weighted lines.
    Row(verticalAlignment = Alignment.CenterVertically) {
        GameArtwork(game, snapshot.settings.adultProtection, Modifier.size(width = 86.dp, height = 116.dp))
        Spacer(Modifier.width(Space.lg))
        Column(Modifier.weight(1f)) {
            Text(game.displayTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Spacer(Modifier.height(Space.sm))
            EngineBadge(effectiveEngine)
            if (game.lastPlayed > 0) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    "上次游玩：${DateUtils.getRelativeTimeSpanString(game.lastPlayed)}",
                    style = SupportingTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    Spacer(Modifier.height(Space.md))
    Text(
        "目录：${game.documentId}",
        style = SupportingTextStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(Space.md))
    OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("启动器显示名称") }, singleLine = true)
    SettingSwitchRow("收藏游戏", favorite, { favorite = it })

    Spacer(Modifier.height(Space.lg))
    Text("封面", style = SectionTitleStyle)
    Spacer(Modifier.height(Space.xs))
    Text(
        "封面来源：${game.coverOrigin.label} · 手动替换优先",
        style = SupportingTextStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(Space.sm))
    // Cover actions are a 2×2 grid of equal-weight buttons; each keeps the
    // shared minimum touch height so the grid stays even on small screens.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        ShioriOutlinedButton(
            onClick = { viewModel.openCoverSearch(game) },
            modifier = Modifier.weight(1f),
        ) { Text("在线搜索") }
        ShioriOutlinedButton(
            onClick = { onChooseCover(game) },
            modifier = Modifier.weight(1f),
        ) { Text("本地图片") }
    }
    Spacer(Modifier.height(Space.sm))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        ShioriOutlinedButton(
            onClick = { viewModel.reextractArtwork(game) },
            modifier = Modifier.weight(1f),
        ) { Text("重新提取") }
        ShioriOutlinedButton(
            onClick = { viewModel.restoreDefaultArtwork(game) },
            modifier = Modifier.weight(1f),
        ) { Text("恢复默认") }
    }

    HorizontalDivider(Modifier.padding(vertical = Space.lg))

    Text("启动与显示", style = SectionTitleStyle)
    ChoiceRow("引擎识别修正", engine, listOf<Choice<EngineType?>>(
        Choice(null, "自动识别（${game.detectedEngine.displayName}）"),
        Choice(EngineType.MAJIRO, "强制 Majiro"),
        Choice(EngineType.CATSYSTEM2, "强制 CatSystem2"),
        Choice(EngineType.ENTISGLS, "强制 EntisGLS"),
    ), { engine = it })
    val gls = effectiveEngine == EngineType.ENTISGLS
    val effectiveMode = if (effectiveEngine == EngineType.CATSYSTEM2 && textMode == TextMode.ONLINE)
        TextMode.ORIGINAL else textMode
    if (gls) {
        Text("EntisGLS 需要 Android 10 及以上。语言和字体由游戏自身管理。", style = SupportingTextStyle)
    } else {
        val cs2 = effectiveEngine == EngineType.CATSYSTEM2
        val modes = TextMode.entries.filterNot { cs2 && it == TextMode.ONLINE }
        ChoiceRow("文本与语种", effectiveMode, modes.map { Choice(it, it.label) }, { textMode = it },
            if (cs2 && textMode == TextMode.FOLLOW_GLOBAL && snapshot.settings.textMode == TextMode.ONLINE)
                "全局在线翻译仅支持 Majiro，本游戏使用日语原文" else null)
        val resolver = LocalContext.current.contentResolver
        val patch by produceState<String?>(null, game.treeUri, game.documentId, effectiveEngine) {
            value = null
            value = withContext(Dispatchers.IO) { patchStatus(resolver, game, effectiveEngine) }
        }
        patch?.let {
            Text(it, style = SupportingTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    ChoiceRow("触屏快捷键", touchKeys, triStateChoices, { touchKeys = it })
    if (effectiveEngine == EngineType.MAJIRO) {
        ChoiceRow("字体渲染质量", fontQuality, listOf<Choice<Boolean?>>(
            Choice(null, "跟随全局"),
            Choice(false, "标准"),
            Choice(true, "高清"),
        ), { fontQuality = it })
    }
    ChoiceRow("性能监控浮窗", hud, triStateChoices, { hud = it }, "三个引擎共用全局默认，也可在此单独覆盖")
    HorizontalDivider(Modifier.padding(vertical = Space.lg))
    Text("存档", style = SectionTitleStyle)
    ChoiceRow("读写位置", gameFolderSaves, listOf(
        Choice(false, "应用内部"), Choice(true, "游戏文件夹"),
    ), { gameFolderSaves = it }, "保存设置后下次启动生效。切换位置不会搬动存档。")
    val selected = game.copy(settings = game.settings.copy(engineOverride = engine, textMode = effectiveMode))
    if (gls) {
        Text("若要沿用独立版存档，请选“游戏文件夹”并允许文件访问，游戏会读写原目录的 savedata。", style = SupportingTextStyle)
    } else {
        SaveTransfer(selected, viewModel, requestStorage)
    }
    if (BuildConfig.DEBUG || snapshot.settings.advanced) {
        SettingSwitchRow("隔离存档测试启动", isolated, { isolated = it }, "使用独立临时存档，不读取正式存档")
    }

    Spacer(Modifier.height(Space.lg))
    // Primary action and destructive action are visually separated: the save
    // button is filled and full width, the removal action sits below it as a
    // quiet error-coloured text button.
    ShioriButton(
        onClick = {
            viewModel.updateGameSettings(game, game.settings.copy(
                customTitle = title.trim().takeIf { it.isNotBlank() && it != game.title },
                textMode = effectiveMode,
                favorite = favorite,
                gameFolderSaves = gameFolderSaves,
                engineOverride = engine,
                touchKeys = touchKeys,
                highQualityFont = fontQuality,
                hudEnabled = hud,
                isolated = isolated,
            ))
            onDismiss()
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("保存单游戏设置") }
    Spacer(Modifier.height(Space.sm))
    ShioriTextButton(
        onClick = { removeConfirm = true },
        modifier = Modifier.fillMaxWidth(),
        contentColor = MaterialTheme.colorScheme.error,
    ) { Text("移出游戏库（不删除游戏文件）") }
    Spacer(Modifier.height(Space.xl))
    if (removeConfirm) {
        AlertDialog(
            onDismissRequest = { removeConfirm = false },
            title = { Text("仅移出启动器列表？") },
            text = { Text("保留游戏文件和存档，清除本地封面与图标。自动刷新会跳过此游戏，可用右上角 + 重新扫描目录添加。") },
            confirmButton = {
                TextButton(onClick = {
                    removeConfirm = false
                    viewModel.removeGame(game)
                    onDismiss()
                }) { Text("确认移出", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removeConfirm = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SaveTransfer(game: GameEntry, viewModel: LauncherViewModel, requestStorage: () -> Unit) {
    val working by viewModel.migrating.collectAsStateWithLifecycle()
    val pending by viewModel.savePreview.collectAsStateWithLifecycle()
    val notice by viewModel.saveNotice.collectAsStateWithLifecycle()
    Text(
        if (game.engine == EngineType.CATSYSTEM2) "使用游戏原版 save 目录。原版槽位和 savegen.dat 共用该目录。"
        else "使用游戏的 savedata 或 save 目录。可从游戏功能读取 PC 档，普通存档同时尝试写回同号 .sav。首次覆盖会保留原件。",
        style = SupportingTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(Space.sm))
    if (viewModel.hasStorageAccess(write = true)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            ShioriOutlinedButton({ viewModel.migration(game, true) }, Modifier.weight(1f), !working) { Text("应用 → 游戏") }
            ShioriOutlinedButton({ viewModel.migration(game, false) }, Modifier.weight(1f), !working) { Text("游戏 → 应用") }
        }
    } else {
        ShioriOutlinedButton(requestStorage, Modifier.fillMaxWidth()) { Text("授予游戏目录读写权限") }
    }
    val status = if (working) "正在检查和校验存档…" else notice?.takeIf { it.first == game.id }?.second
    if (status != null) Text(status, style = SupportingTextStyle, color = MaterialTheme.colorScheme.onSurface)
    pending?.takeIf { it.game.id == game.id }?.let { preview ->
        val plan = preview.plan
        val directory = preview.locations.external.name
        val direction = if (plan.toGame) "应用内部 → $directory" else "$directory → 应用内部"
        AlertDialog(
            onDismissRequest = viewModel::dismissMigration,
            title = { Text("确认迁移存档") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Text("${game.displayTitle} · ${game.engine.displayName}")
                    Text(direction, fontWeight = FontWeight.Bold)
                    Text("将复制 ${plan.names.size} 个差异文件，共 %.2f MiB。源存档保留。".format(plan.bytes / 1048576.0))
                    if (plan.conflicts.isNotEmpty()) {
                        Text("将备份并替换 ${plan.conflicts.size} 个同名文件", color = MaterialTheme.colorScheme.error)
                        Text(plan.conflicts.take(5).joinToString("\n"), style = SupportingTextStyle)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.migration(preview.game, plan.toGame, preview) }) { Text("确认迁移") } },
            dismissButton = { TextButton(onClick = viewModel::dismissMigration) { Text("取消") } },
        )
    }
}

private val triStateChoices: List<Choice<Boolean?>> = listOf(
    Choice<Boolean?>(null, "跟随全局"),
    Choice(true, "开启"),
    Choice(false, "关闭"),
)
