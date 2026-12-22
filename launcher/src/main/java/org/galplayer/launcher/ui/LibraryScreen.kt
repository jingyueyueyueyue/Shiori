package org.galplayer.launcher.ui

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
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
    onRequestStorageAccess: (GameEntry?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var engineFilter by rememberSaveable { mutableStateOf<EngineType?>(null) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var recentFirst by rememberSaveable { mutableStateOf(false) }
    var addExpanded by remember { mutableStateOf(false) }
    val width = windowSize().width
    val shortWindow = windowSize().height < 460.dp
    val focus = LocalFocusManager.current
    val searching = query.isNotEmpty() || favoritesOnly || engineFilter != null
    fun resetFilters() {
        query = ""
        engineFilter = null
        favoritesOnly = false
        focus.clearFocus()
    }
    BackHandler(searching) { resetFilters() }
    val minCardWidth = when {
        LocalDensity.current.fontScale > 1.25f -> 144.dp
        width < 360.dp -> 124.dp
        width < 600.dp -> 98.dp
        else -> 144.dp
    }
    val games = remember(snapshot.games, engineFilter, favoritesOnly, recentFirst, query) {
        val term = query.trim()
        val filtered = snapshot.games.filter { game ->
            (!favoritesOnly || game.settings.favorite) && (engineFilter == null || game.engine == engineFilter) &&
                (term.isEmpty() || game.displayTitle.contains(term, true) || game.title.contains(term, true)
                    || game.documentId.contains(term, true))
        }
        if (recentFirst) filtered.sortedByDescending { it.lastPlayed } else filtered
    }
    val recent = remember(games) {
        games.asSequence().filter { it.lastPlayed > 0 && it.available }.maxByOrNull { it.lastPlayed }
    }
    val needsStorage = remember(games) { games.any { it.engine == EngineType.CATSYSTEM2 } } &&
        !viewModel.hasStorageAccess()
    val majiro = snapshot.games.count { it.engine == EngineType.MAJIRO }
    val gls = snapshot.games.count { it.engine == EngineType.ENTISGLS }
    fun play(game: GameEntry) {
        if (game.available && viewModel.requiresStorage(game)) {
            onRequestStorageAccess(game)
        } else viewModel.launchGame(game)
    }

    val searchBar: @Composable (Modifier) -> Unit = { field ->
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = field,
            placeholder = { Text("搜索游戏或目录", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            shape = RoundedCornerShape(Radius.pill),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Rounded.Close, "清空搜索")
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = ShioriTones.card,
                unfocusedContainerColor = ShioriTones.card,
                unfocusedBorderColor = ShioriTones.hairline,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
    val inlineSearch = width >= 720.dp || (shortWindow && width >= 530.dp)
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = PageGutter, end = PageGutter, top = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!inlineSearch || width >= 800.dp) {
                Column(Modifier.weight(1f)) {
                    Text("游戏库", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        if (games.size != snapshot.games.size) "显示 ${games.size} / ${snapshot.games.size} 个游戏"
                        else "Majiro $majiro  ·  CS2 ${snapshot.games.size - majiro - gls}  ·  GLS $gls",
                        style = SupportingTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (inlineSearch) {
                searchBar(Modifier.weight(1.5f))
                Spacer(Modifier.width(Space.md))
            }
            Surface(
                shape = RoundedCornerShape(Radius.pill),
                color = ShioriTones.card,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = { addExpanded = true },
                            modifier = Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50))) {
                            Icon(Icons.Rounded.Add, "添加游戏目录", tint = MaterialTheme.colorScheme.onPrimary)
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
                            if (snapshot.coverBatchRunning) "取消批量获取封面" else "批量获取封面",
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

        if (!inlineSearch) {
            Spacer(Modifier.height(Space.md))
            searchBar(Modifier.fillMaxWidth().padding(horizontal = PageGutter))
        }
        Spacer(Modifier.height(if (shortWindow) Space.xs else Space.sm))

        val filterColors = FilterChipDefaults.filterChipColors(
            containerColor = ShioriTones.inset,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PageGutter),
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
            FilterChip(
                selected = engineFilter == EngineType.ENTISGLS,
                onClick = { engineFilter = EngineType.ENTISGLS },
                label = { Text("EntisGLS") },
                colors = filterColors,
            )
            FilterChip(
                selected = favoritesOnly,
                onClick = { favoritesOnly = !favoritesOnly },
                label = { Text("收藏") },
                colors = filterColors,
            )
            FilterChip(
                selected = recentFirst,
                onClick = { recentFirst = !recentFirst },
                label = { Text(if (recentFirst) "最近游玩优先" else "按名称排序") },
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
            columns = GridCells.Adaptive(minCardWidth),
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
            if (snapshot.settings.showRecent && recent != null && !searching && !recentFirst) {
                item(key = "recent", contentType = "recent", span = { GridItemSpan(maxLineSpan) }) {
                    RecentGameCard(recent, snapshot.settings.adultProtection, onPlay = { play(recent) })
                }
            }
            if (needsStorage) {
                item(key = "storage", contentType = "storage", span = { GridItemSpan(maxLineSpan) }) {
                    GlassCard {
                        Text("CS2 文件访问权限", style = SectionTitleStyle)
                        Text(
                            "CatSystem2 使用本地文件路径。授予“所有文件访问”后即可直接启动，不会修改游戏文件。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ShioriButton(onClick = { onRequestStorageAccess(null) }) { Text("前往授权") }
                    }
                }
            }
            if (games.isEmpty() && !snapshot.scanning) {
                item(key = "empty", contentType = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        if (snapshot.games.isEmpty()) {
                            "选择总目录批量导入，或用右上角的 + 添加单个游戏。"
                        } else if (favoritesOnly && snapshot.games.none { it.settings.favorite }) {
                            "长按游戏卡片，开启「收藏游戏」并保存。"
                        } else {
                            "没有符合当前筛选条件的游戏。"
                        },
                    )
                }
                item(key = "empty-action", contentType = "empty-action", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (searching) {
                            ShioriOutlinedButton(onClick = ::resetFilters) { Text("重置筛选") }
                        } else {
                            ShioriButton(onClick = { onChooseDirectory(ScanMode.RECURSIVE) }) { Text("选择游戏目录") }
                        }
                    }
                }
            }
            items(games, key = { it.id }, contentType = { "game" }) { game ->
                GameCard(
                    game,
                    snapshot.settings.posterMode,
                    snapshot.settings.adultProtection,
                    onClick = { play(game) },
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
                if (game.settings.favorite) {
                    Icon(Icons.Rounded.Star, "已收藏", Modifier.align(Alignment.TopEnd).padding(Space.sm)
                        .background(Color(0xB018232A), RoundedCornerShape(50)).padding(Space.xs).size(18.dp),
                        tint = Color(0xFFFFDB75))
                }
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
    val cover = if (adultProtection && game.coverSensitive) null else rememberArtwork(game.coverPath, coverSize(), game.artworkRevision)
    val compact = windowSize().width < 400.dp || LocalDensity.current.fontScale > 1.25f
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.985f else 1f, label = "hero-press")
    // Keep white text legible on the darkened cover.
    val heroBase = lerp(MaterialTheme.colorScheme.primary, Color.Black, 0.72f)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 166.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(Radius.hero)),
        color = heroBase,
        interactionSource = interaction,
        onClick = onPlay,
    ) {
        Box(Modifier.fillMaxWidth()) {
            if (cover != null) {
                Image(
                    cover,
                    null,
                    Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    alpha = 0.32f,
                )
            }
            Box(Modifier.matchParentSize().background(heroBase.copy(alpha = 0.55f)))
            Row(Modifier.fillMaxWidth().padding(Space.lg), verticalAlignment = Alignment.CenterVertically) {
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
                        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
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
                if (!compact) {
                    Spacer(Modifier.width(Space.md))
                    GameArtwork(game, adultProtection, Modifier.width(88.dp).height(118.dp))
                }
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
