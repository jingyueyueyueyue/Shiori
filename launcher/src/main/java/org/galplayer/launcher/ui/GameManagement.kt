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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    onDismiss: () -> Unit,
) {
    val expanded = LocalConfiguration.current.screenWidthDp >= 840
    val content: @Composable ColumnScope.() -> Unit = {
        GameManagementContent(game, snapshot, viewModel, onChooseCover, onDismiss)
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
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.lg),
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
    onDismiss: () -> Unit,
) {
    var title by remember(game.id) { mutableStateOf(game.displayTitle) }
    var textMode by remember(game.id) { mutableStateOf(game.settings.textMode) }
    var engine by remember(game.id) { mutableStateOf(game.settings.engineOverride) }
    var touchKeys by remember(game.id) { mutableStateOf(game.settings.touchKeys) }
    var fontQuality by remember(game.id) { mutableStateOf(game.settings.highQualityFont) }
    var hud by remember(game.id) { mutableStateOf(game.settings.hudEnabled) }
    var isolated by remember(game.id) { mutableStateOf(game.settings.isolated) }
    var removeConfirm by remember { mutableStateOf(false) }

    // Header: artwork, then a title block whose levels are title → badge →
    // last-played, instead of three equally weighted lines.
    Row(verticalAlignment = Alignment.CenterVertically) {
        GameArtwork(game, snapshot.settings.adultProtection, Modifier.size(width = 86.dp, height = 116.dp))
        Spacer(Modifier.width(Space.lg))
        Column(Modifier.weight(1f)) {
            Text("单游戏管理", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(Space.sm))
            EngineBadge(game.engine)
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

    Spacer(Modifier.height(Space.lg))
    Text("游戏信息与封面", style = SectionTitleStyle)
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

    ChoiceRow("文本与语种", textMode, TextMode.entries.map { Choice(it, it.label) }, { textMode = it },
        "CS2 使用在线翻译时回退为日语原文")
    ChoiceRow("引擎识别修正", engine, listOf<Choice<EngineType?>>(
        Choice(null, "自动识别（${game.detectedEngine.displayName}）"),
        Choice(EngineType.MAJIRO, "强制 Majiro"),
        Choice(EngineType.CATSYSTEM2, "强制 CatSystem2"),
    ), { engine = it })
    if (game.engine == EngineType.MAJIRO) {
        ChoiceRow("触屏快捷键", touchKeys, triStateChoices, { touchKeys = it })
        ChoiceRow("字体渲染质量", fontQuality, listOf<Choice<Boolean?>>(
            Choice(null, "跟随全局"),
            Choice(false, "标准"),
            Choice(true, "高清"),
        ), { fontQuality = it })
    }
    ChoiceRow("性能监控浮窗", hud, triStateChoices, { hud = it }, "两个引擎共用全局默认，也可在此单独覆盖")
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
                textMode = textMode,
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
            text = { Text("仅从启动器列表移除该游戏图标及本地封面／图标缓存，设备存储中的游戏本体文件夹和游戏存档均会完整保留，不会被删除。") },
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

private val triStateChoices: List<Choice<Boolean?>> = listOf(
    Choice<Boolean?>(null, "跟随全局"),
    Choice(true, "开启"),
    Choice(false, "关闭"),
)
