package org.galplayer.launcher.ui

import android.text.format.DateUtils
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.galplayer.launcher.LauncherViewModel
import org.galplayer.launcher.model.EngineType
import org.galplayer.launcher.model.GameEntry
import org.galplayer.launcher.model.LibrarySnapshot
import org.galplayer.launcher.model.ScanMode

@Composable
fun LibraryScreen(
    snapshot: LibrarySnapshot,
    viewModel: LauncherViewModel,
    onChooseDirectory: (ScanMode) -> Unit,
    onManageGame: (GameEntry) -> Unit,
    onRequestStorageAccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var engineFilter by remember { mutableStateOf<EngineType?>(null) }
    var addExpanded by remember { mutableStateOf(false) }
    val width = LocalConfiguration.current.screenWidthDp
    val columns = when {
        width < 360 -> 2
        width < 600 -> 3
        width < 840 -> 4
        else -> (width / 176).coerceIn(5, 6)
    }
    val games = snapshot.games.filter { game ->
        (engineFilter == null || game.engine == engineFilter) &&
            (query.isBlank() || listOf(game.displayTitle, game.title, game.documentId).any { it.contains(query, true) })
    }
    val recent = snapshot.games.filter { it.lastPlayed > 0 && it.available }.maxByOrNull { it.lastPlayed }
    val majiro = snapshot.games.count { it.engine == EngineType.MAJIRO }

    Column(modifier.fillMaxSize()) {
        // Page header: title block on the left, one grouped action cluster on
        // the right. Keeping the actions together stops the toolbar from
        // reading as three unrelated icons.
        Row(
            Modifier.fillMaxWidth().padding(start = PageGutter, end = PageGutter, top = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("游戏库", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "${snapshot.games.size} 个游戏 · Majiro $majiro / CS2 ${snapshot.games.size - majiro}",
                    style = SupportingTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = RoundedCornerShape(Radius.pill),
                color = ShioriTones.inset,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = { addExpanded = true }) {
                            Icon(Icons.Rounded.Add, "添加游戏目录")
                        }
                        DropdownMenu(addExpanded, { addExpanded = false }) {
                            DropdownMenuItem(text = { Text("扫描游戏目录（含子文件夹）") }, onClick = {
                                addExpanded = false
                                onChooseDirectory(ScanMode.RECURSIVE)
                            })
                            DropdownMenuItem(text = { Text("单独添加游戏文件夹") }, onClick = {
                                addExpanded = false
                                onChooseDirectory(ScanMode.SINGLE)
                            })
                        }
                    }
                    IconButton(onClick = {
                        if (snapshot.coverBatchRunning) viewModel.cancelCoverBatch() else viewModel.refreshCovers()
                    }) {
                        Icon(
                            if (snapshot.coverBatchRunning) Icons.Rounded.Close else Icons.Rounded.CloudDownload,
                            "获取或重新匹配封面，取消批量任务",
                        )
                    }
                    if (snapshot.scanning) {
                        CircularProgressIndicator(
                            Modifier.size(MinTouchTarget).padding(Space.md),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        IconButton(onClick = { viewModel.refresh() }) { Icon(Icons.Rounded.Refresh, "刷新扫描") }
                    }
                }
            }
        }

        Spacer(Modifier.height(Space.sm))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = PageGutter),
            placeholder = { Text("按游戏名、别名或目录名搜索") },
            singleLine = true,
            shape = RoundedCornerShape(Radius.pill),
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = ShioriTones.card,
                unfocusedContainerColor = ShioriTones.inset,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )

        Spacer(Modifier.height(Space.sm))

        val filterColors = FilterChipDefaults.filterChipColors(
            containerColor = ShioriTones.inset,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PageGutter),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            FilterChip(
                selected = engineFilter == null,
                onClick = { engineFilter = null },
                label = { Text("全部") },
                colors = filterColors,
            )
            FilterChip(
                selected = engineFilter == EngineType.MAJIRO,
                onClick = { engineFilter = EngineType.MAJIRO },
                label = { Text("Majiro") },
                colors = filterColors,
            )
            FilterChip(
                selected = engineFilter == EngineType.CATSYSTEM2,
                onClick = { engineFilter = EngineType.CATSYSTEM2 },
                label = { Text("CS2") },
                colors = filterColors,
            )
        }

        // Batch cover progress now has a real bar instead of a bare caption, so
        // a long-running task is legible at a glance.
        snapshot.coverBatchProgress?.let { (done, total) ->
            Column(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = Space.sm)) {
                Text(
                    "封面获取 $done / $total",
                    style = SupportingTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Space.xs))
                LinearProgressIndicator(
                    progress = { if (total > 0) done.toFloat() / total else 0f },
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PageGutter,
                end = PageGutter,
                top = Space.md,
                bottom = Space.xxl,
            ),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.lg),
        ) {
            if (snapshot.settings.showRecent && recent != null) {
                item(key = "recent", span = { GridItemSpan(maxLineSpan) }) {
                    RecentGameCard(recent, snapshot.settings.adultProtection, onPlay = { viewModel.launchGame(recent) })
                }
            }
            if (snapshot.games.any { it.engine == EngineType.CATSYSTEM2 } && !viewModel.hasStorageAccess()) {
                item(key = "storage", span = { GridItemSpan(maxLineSpan) }) {
                    GlassCard {
                        Text("CS2 文件访问权限", style = SectionTitleStyle)
                        Text(
                            "CatSystem2 使用本地文件路径。授予“所有文件访问”后即可直接启动，不会修改游戏文件。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ShioriButton(onClick = onRequestStorageAccess) { Text("前往授权") }
                    }
                }
            }
            if (games.isEmpty() && !snapshot.scanning) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        if (snapshot.games.isEmpty()) {
                            "还没有游戏。点击右上角 + 选择总目录或单独的游戏文件夹。"
                        } else {
                            "没有符合当前筛选条件的游戏。"
                        },
                    )
                }
            }
            items(games, key = { it.id }) { game ->
                GameCard(
                    game,
                    snapshot.settings.posterMode,
                    snapshot.settings.adultProtection,
                    onClick = { viewModel.launchGame(game) },
                    onLongClick = { onManageGame(game) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameCard(
    game: GameEntry,
    posterMode: Boolean,
    adultProtection: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    // Press feedback: the card dips slightly while held, which makes it clear
    // the whole poster is the tap target and distinguishes tap from long-press.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "card-press")
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CardShape)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = CardShape,
        color = ShioriTones.card,
        shadowElevation = if (pressed) 0.dp else 2.dp,
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(if (posterMode) 0.75f else 1f)) {
                GameArtwork(game, adultProtection, Modifier.fillMaxSize(), posterMode)
                Box(Modifier.align(Alignment.TopStart).padding(Space.sm)) { EngineBadge(game.engine) }
                if (!game.available) {
                    Surface(
                        Modifier.align(Alignment.BottomCenter).padding(Space.sm),
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            "目录不可达",
                            Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
            Text(
                game.displayTitle,
                Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.md),
                maxLines = if (posterMode) 2 else 1,
                minLines = if (posterMode) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun RecentGameCard(game: GameEntry, adultProtection: Boolean, onPlay: () -> Unit) {
    val cover = rememberArtwork(game.coverPath)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.985f else 1f, label = "hero-press")
    // The hero keeps white text over a blurred cover, so its base has to stay
    // dark. It used to be a fixed blue-grey, which turned muddy under warm
    // palettes; it is now the accent deepened toward black, so it stays dark
    // and still belongs to the active theme.
    val heroBase = lerp(MaterialTheme.colorScheme.primary, Color.Black, 0.72f)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(Radius.hero)),
        color = heroBase,
        interactionSource = interaction,
        onClick = onPlay,
    ) {
        Box(Modifier.fillMaxSize()) {
            if (cover != null) {
                Image(
                    cover,
                    null,
                    Modifier.fillMaxSize().blur(20.dp),
                    contentScale = ContentScale.Crop,
                    alpha = 0.55f,
                )
            }
            Box(Modifier.fillMaxSize().background(heroBase.copy(alpha = 0.55f)))
            Row(Modifier.fillMaxSize().padding(Space.lg), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    EngineBadge(game.engine)
                    Spacer(Modifier.height(Space.md))
                    Text(
                        "最近游玩",
                        color = Color.White.copy(alpha = 0.76f),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        game.displayTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        DateUtils.getRelativeTimeSpanString(game.lastPlayed).toString(),
                        color = Color.White.copy(alpha = 0.72f),
                        style = SupportingTextStyle,
                    )
                }
                Spacer(Modifier.width(Space.md))
                GameArtwork(game, adultProtection, Modifier.width(88.dp).height(118.dp))
                Spacer(Modifier.width(Space.sm))
                // The hero already launches on tap; this button is the explicit
                // affordance, so it gets a filled container rather than a bare icon.
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.22f),
                    modifier = Modifier.size(MinTouchTarget),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            "直接续玩",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
        }
    }
}
