package org.galplayer.launcher

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.galplayer.launcher.artwork.ArtworkCache
import org.galplayer.launcher.artwork.TitleNormalizer
import org.galplayer.launcher.cover.CoverCandidate
import org.galplayer.launcher.cover.CoverSearchClient
import org.galplayer.launcher.model.CoverOrigin
import org.galplayer.launcher.data.LauncherStore
import org.galplayer.launcher.data.SaveLocations
import org.galplayer.launcher.model.EngineType
import org.galplayer.launcher.diagnostics.DiagnosticsExporter
import org.galplayer.launcher.launch.GameLauncher
import org.galplayer.launcher.model.GameEntry
import org.galplayer.launcher.model.GlobalSettings
import org.galplayer.launcher.model.LaunchOutcome
import org.galplayer.launcher.model.LibrarySnapshot
import org.galplayer.launcher.model.PerGameSettings
import org.galplayer.launcher.model.ScanMode
import org.galplayer.launcher.model.ScanRoot
import org.galplayer.launcher.model.TextMode
import org.galplayer.launcher.scan.GameScanner
import org.galplayer.launcher.scan.ScanBatch
import org.galplayer.launcher.settings.TranslationController
import org.galplayer.launcher.settings.TranslationSnapshot
import org.majiro.player.AppearanceSettings

data class OperationState(
    val scanning: Boolean = false,
    val coverBatchRunning: Boolean = false,
    val coverBatchProgress: Pair<Int, Int>? = null,
    val message: String? = null,
)

data class CoverSearchState(
    val gameId: String? = null,
    val query: String = "",
    val loading: Boolean = false,
    val results: List<CoverCandidate> = emptyList(),
    val error: String? = null,
)

class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    private val store = LauncherStore(application)
    private val scanner = GameScanner(application)
    private val artwork = ArtworkCache(application)
    private val covers = CoverSearchClient()
    private val gameLauncher = GameLauncher(application, store)
    private val translationController = TranslationController(application)
    private val diagnostics = DiagnosticsExporter(application)
    private val operation = MutableStateFlow(OperationState())
    private val coverSearchMutable = MutableStateFlow(CoverSearchState())
    private val pendingSingleUri = MutableStateFlow<String?>(null)
    private val translationMutable = MutableStateFlow(translationController.load())
    private var coverSearchJob: Job? = null
    private var coverBatchJob: Job? = null
    private val artworkLock = Any()
    private var scanJob: Job? = null

    private enum class CoverFetchOutcome { SAVED, NO_MATCH, FAILED, UNCHANGED }

    val snapshot: StateFlow<LibrarySnapshot> = combine(
        store.games, store.roots, store.settings, operation,
    ) { games, roots, settings, state ->
        LibrarySnapshot(games, roots, settings, state.scanning, state.coverBatchRunning, state.coverBatchProgress, state.message)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        LibrarySnapshot(store.games.value, store.roots.value, store.settings.value),
    )
    val coverSearch: StateFlow<CoverSearchState> = coverSearchMutable.asStateFlow()
    val singleGameMissing: StateFlow<String?> = pendingSingleUri.asStateFlow()
    val translation: StateFlow<TranslationSnapshot> = translationMutable.asStateFlow()

    fun scanFolder(uri: String, mode: ScanMode) {
        val previous = scanJob
        scanJob = viewModelScope.launch {
            previous?.join()
            setOperation { it.copy(scanning = true, message = null) }
            try {
                val root = ScanRoot(uri, mode == ScanMode.RECURSIVE)
                val batch = scanner.scan(root)
                if (mode == ScanMode.SINGLE && batch.games.isEmpty()) {
                    pendingSingleUri.value = uri
                    return@launch
                }
                store.addRoot(root)
                val added = mergeBatch(batch, explicitScan = true)
                val removed = removeMissingGames(batch.games.map { it.id }.toSet())
                if (store.settings.value.autoCover) {
                    batch.games.forEach { game ->
                        store.games.value.firstOrNull {
                            it.id == game.id && it.coverOrigin != CoverOrigin.MANUAL &&
                                (it.coverPath == null || it.coverOrigin == CoverOrigin.AUTOMATIC)
                        }?.let { fetchAutomatic(it) }
                    }
                }
                val message = buildString {
                    append("发现 ${batch.games.size} 个游戏，新增 $added 个")
                    if (removed > 0) append("，自动清理 $removed 个已删除目录")
                    if (batch.unreadable > 0) append("，${batch.unreadable} 个目录不可读")
                }
                setOperation { it.copy(message = message) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                setOperation { it.copy(message = error.message ?: "扫描失败") }
            } finally {
                setOperation { it.copy(scanning = false) }
            }
        }
    }

    fun refresh(refreshAutomaticCovers: Boolean = true) {
        if (scanJob?.isActive == true) return
        val roots = store.roots.value
        if (roots.isEmpty()) {
            if (refreshAutomaticCovers) setOperation { it.copy(message = "请先添加游戏目录") }
            return
        }
        scanJob = viewModelScope.launch {
            setOperation { it.copy(scanning = true) }
            var added = 0
            var unreadable = 0
            var failed = 0
            val foundIds = mutableSetOf<String>()
            val scannedRoots = mutableSetOf<String>()
            try {
                roots.forEach { root ->
                    try {
                        val batch = scanner.scan(root)
                        added += mergeBatch(batch)
                        unreadable += batch.unreadable
                        foundIds += batch.games.map { it.id }
                        if (batch.unreadable == 0) scannedRoots += root.uri
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed++
                    }
                }
                store.markUnavailableExcept(scannedRoots, foundIds)
                val removed = removeMissingGames(foundIds)
                val coverOutcomes = if (refreshAutomaticCovers && store.settings.value.autoCover) {
                    automaticCoverTargets().map { fetchAutomatic(it) }
                } else {
                    emptyList()
                }
                if (refreshAutomaticCovers || added + removed + failed + unreadable > 0) setOperation {
                    it.copy(message = "刷新完成，新增 $added 个；$unreadable 个目录不可读，$failed 个根目录扫描失败" +
                        (if (removed > 0) "；自动清理 $removed 个已删除目录" else "") +
                        coverOutcomeSummary(coverOutcomes))
                }
            } finally {
                setOperation { it.copy(scanning = false) }
            }
        }
    }

    private suspend fun removeMissingGames(foundIds: Set<String>): Int {
        val missing = scanner.missingGameIds(store.games.value.filter { it.id !in foundIds })
        if (missing.isEmpty()) return 0
        return withContext(Dispatchers.IO) {
            synchronized(artworkLock) {
                val removed = store.removeGames(missing)
                removed.forEach { artwork.clearFor(it.id) }
                removed.size
            }
        }
    }

    fun launchGame(game: GameEntry) {
        if (transferring.value) {
            showMessage("正在迁移存档，请稍后启动")
            return
        }
        when (val result = gameLauncher.launch(game, store.settings.value)) {
            LaunchOutcome.Dispatched -> Unit
            LaunchOutcome.StoragePermissionRequired -> setOperation { it.copy(message = "此存储方式需要文件访问权限，请在设置中授权后重试") }
            is LaunchOutcome.Failed -> setOperation { it.copy(message = "启动失败：${result.detail}") }
        }
    }

    fun hasStorageAccess(write: Boolean = false): Boolean = gameLauncher.hasStorageAccess(write)
    fun storagePermissionIntent() = gameLauncher.storagePermissionIntent()
    fun gameById(id: String) = store.games.value.firstOrNull { it.id == id }

    fun requiresStorage(game: GameEntry): Boolean {
        val isolated = game.settings.isolated && (BuildConfig.DEBUG || store.settings.value.advanced)
        val external = game.settings.gameFolderSaves && !isolated
        return (game.engine == EngineType.CATSYSTEM2 || external) && !hasStorageAccess(external)
    }

    data class SavePreview(val game: GameEntry, val locations: SaveLocations, val plan: SaveLocations.Plan)
    private val transferring = MutableStateFlow(false)
    val migrating = transferring.asStateFlow()
    private val savePreviewMutable = MutableStateFlow<SavePreview?>(null)
    val savePreview = savePreviewMutable.asStateFlow()
    private val saveNoticeMutable = MutableStateFlow<Pair<String, String>?>(null)
    val saveNotice = saveNoticeMutable.asStateFlow()

    fun dismissMigration() { savePreviewMutable.value = null }

    fun migration(game: GameEntry, toGame: Boolean, confirmed: SavePreview? = null) {
        if (!transferring.compareAndSet(false, true)) return
        savePreviewMutable.value = null
        saveNoticeMutable.value = null
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val locations = gameLauncher.saveLocations(game)
                    if (confirmed == null) {
                        SavePreview(game, locations, locations.preview(toGame))
                    } else {
                        require(game.id == confirmed.game.id && locations.internal == confirmed.locations.internal &&
                                locations.external == confirmed.locations.external && confirmed.plan.toGame == toGame) {
                            "目标路径已变化，请重新检查"
                        }
                        locations.migrate(confirmed.plan)
                        confirmed
                    }
                }
                when {
                    result.plan.names.isEmpty() -> saveNoticeMutable.value = game.id to "没有可迁移的差异文件"
                    confirmed == null -> savePreviewMutable.value = result
                    else -> saveNoticeMutable.value = game.id to "迁移完成，已校验 ${result.plan.names.size} 个文件。源存档保留。"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                saveNoticeMutable.value = game.id to ("迁移失败 · " + (error.message ?: "请检查存档目录"))
            } finally {
                transferring.value = false
            }
        }
    }

    fun updateSettings(transform: (GlobalSettings) -> GlobalSettings) {
        viewModelScope.launch(Dispatchers.IO) {
            val previous = store.settings.value
            store.updateSettings(transform)
            val updated = store.settings.value
            runCatching {
                if (updated.themeMode != previous.themeMode) {
                    AppearanceSettings.set(getApplication(), updated.themeMode.id)
                }
                if (updated.textMode != previous.textMode) {
                    val current = translationMutable.value
                    translationController.save(updated.textMode, current)
                }
            }.onFailure { error -> setOperation { it.copy(message = error.message ?: "设置保存失败") } }
        }
    }

    fun updateGameSettings(game: GameEntry, settings: PerGameSettings) {
        store.updateGame(game.id) { it.copy(settings = settings) }
        setOperation { it.copy(message = "已保存单游戏设置") }
    }

    fun removeGame(game: GameEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(artworkLock) {
                store.removeGame(game.id)
                artwork.clearFor(game.id)
            }
            setOperation { it.copy(message = "已移出游戏库，游戏文件与存档未改动") }
        }
    }

    fun removeRoot(uri: String) {
        store.removeRoot(uri)
        setOperation { it.copy(message = "已移除扫描根目录，已添加游戏与设备文件均保留") }
    }

    fun importCover(game: GameEntry, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            coverWrite(game.id) {
                val path = artwork.importCover(game.id, uri)
                if (path != null) {
                    store.updateGame(game.id) {
                        it.copy(coverPath = path, coverSensitive = false, coverOrigin = CoverOrigin.MANUAL,
                            artworkRevision = it.artworkRevision + 1)
                    }
                    setOperation { it.copy(message = "封面已更新") }
                } else {
                    setOperation { it.copy(message = "无法读取所选图片") }
                }
            }
        }
    }

    fun reextractArtwork(game: GameEntry) = reextractWithOrigin(game, CoverOrigin.MANUAL)

    private fun reextractWithOrigin(game: GameEntry, origin: CoverOrigin) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val metadata = scanner.metadataFor(game)
                coverWrite(game.id) {
                    val extracted = artwork.extractLocal(game.id, metadata)
                    store.updateGame(game.id) {
                        it.copy(
                            artworkRevision = it.artworkRevision + 1,
                            title = metadata.title,
                            coverPath = extracted.coverPath,
                            iconPath = extracted.iconPath,
                            coverSensitive = false,
                            coverOrigin = if (extracted.coverPath == null) CoverOrigin.NONE else origin,
                        )
                    }
                }
                setOperation { it.copy(message = "已重新读取本地标题与图像") }
            }.onFailure { error -> setOperation { it.copy(message = error.message ?: "本地取图失败") } }
        }
    }

    fun restoreDefaultArtwork(game: GameEntry) {
        reextractWithOrigin(game, CoverOrigin.LOCAL)
    }

    fun openCoverSearch(game: GameEntry) {
        coverSearchJob?.cancel()
        val productId = TitleNormalizer.productId(game.documentId)
        val query = listOfNotNull(game.displayTitle, productId).joinToString(" ")
        coverSearchMutable.value = CoverSearchState(game.id, query)
        searchCovers(query)
    }

    fun closeCoverSearch() {
        coverSearchJob?.cancel()
        coverSearchMutable.value = CoverSearchState()
    }

    fun searchCovers(query: String) {
        if (query.isBlank()) return
        coverSearchJob?.cancel()
        coverSearchMutable.update { it.copy(query = query, loading = true, results = emptyList(), error = null) }
        coverSearchJob = viewModelScope.launch {
            try {
                val report = withContext(Dispatchers.IO) {
                    covers.searchDetailed(query, store.settings.value.coverPriority)
                }
                val error = when {
                    report.results.isEmpty() && report.failures.isNotEmpty() ->
                        "封面源连接失败：${report.failures.joinToString("；")}"
                    report.results.isEmpty() -> "未找到封面"
                    report.failures.isNotEmpty() -> "部分来源不可用：${report.failures.joinToString("；")}"
                    else -> null
                }
                coverSearchMutable.update { it.copy(results = report.results, loading = false, error = error) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                coverSearchMutable.update { it.copy(loading = false, error = error.message ?: "封面搜索失败") }
            }
        }
    }

    fun selectCover(candidate: CoverCandidate) {
        val gameId = coverSearchMutable.value.gameId ?: return
        coverSearchJob?.cancel()
        coverSearchJob = viewModelScope.launch {
            coverSearchMutable.update { it.copy(loading = true, error = null) }
            try {
                withContext(Dispatchers.IO) {
                    val bytes = covers.download(candidate.url)
                    ensureActive()
                    coverWrite(gameId) {
                        val path = artwork.saveCover(gameId, bytes) ?: error("图片解码失败")
                        store.updateGame(gameId) {
                            it.copy(coverPath = path, coverSensitive = candidate.sensitive, coverOrigin = CoverOrigin.MANUAL,
                                artworkRevision = it.artworkRevision + 1)
                        }
                    }
                }
                coverSearchMutable.value = CoverSearchState()
                setOperation { it.copy(message = "封面已下载并保存") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                coverSearchMutable.update { it.copy(loading = false, error = error.message ?: "封面下载失败") }
            }
        }
    }

    fun refreshCovers() {
        if (coverBatchJob?.isActive == true) return
        val targets = automaticCoverTargets()
        if (targets.isEmpty()) {
            setOperation { it.copy(message = "没有需要在线更新的封面，本地与手动封面保持不变") }
            return
        }
        coverBatchJob = viewModelScope.launch(Dispatchers.IO) {
            setOperation { it.copy(coverBatchRunning = true, coverBatchProgress = 0 to targets.size, message = null) }
            try {
                val outcomes = targets.mapIndexed { index, game ->
                    val outcome = fetchAutomatic(game)
                    setOperation { it.copy(coverBatchProgress = index + 1 to targets.size) }
                    outcome
                }
                setOperation { it.copy(message = "封面处理完成" + coverOutcomeSummary(outcomes)) }
            } finally {
                setOperation { it.copy(coverBatchRunning = false, coverBatchProgress = null) }
            }
        }
    }

    fun cancelCoverBatch() {
        coverBatchJob?.cancel()
    }

    fun clearArtworkCache() {
        cancelCoverBatch()
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(artworkLock) {
                artwork.clearAll()
                store.clearArtwork()
            }
            setOperation { it.copy(message = "启动器封面与图标缓存已清理") }
        }
    }

    suspend fun artworkCacheSize(): Long = withContext(Dispatchers.IO) { artwork.sizeBytes() }

    fun reloadTranslation() {
        translationMutable.value = translationController.load()
    }

    fun saveTranslation(snapshot: TranslationSnapshot) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                translationController.save(store.settings.value.textMode, snapshot)
                translationMutable.update { snapshot.copy(models = it.models, modelSource = it.modelSource, fetching = it.fetching) }
                setOperation { it.copy(message = "翻译服务设置已加密保存") }
            }.onFailure { error -> setOperation { it.copy(message = error.message ?: "翻译设置保存失败") } }
        }
    }

    fun fetchTranslationModels(snapshot: TranslationSnapshot) {
        if (translationMutable.value.fetching) return
        viewModelScope.launch {
            translationMutable.update { it.copy(fetching = true) }
            try {
                val models = translationController.fetchModels(snapshot.url, snapshot.key)
                translationMutable.update { it.copy(modelSource = snapshot.url, models = models) }
                setOperation { it.copy(message = "已读取 ${models.size} 个模型") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                setOperation { it.copy(message = error.message ?: "模型读取失败") }
            } finally {
                translationMutable.update { it.copy(fetching = false) }
            }
        }
    }

    fun importFont(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use {
                    org.galplayer.launcher.artwork.ImageCodec.readLimited(it, 64 * 1024 * 1024)
                } ?: throw IllegalArgumentException("无法读取字体")
                if (bytes.size < 12) throw IllegalArgumentException("字体文件无效")
                val signature = bytes.copyOf(4).toString(Charsets.US_ASCII)
                val valid = signature == "OTTO" || signature == "ttcf" || signature == "true" ||
                    bytes.copyOf(4).contentEquals(byteArrayOf(0, 1, 0, 0))
                if (!valid) throw IllegalArgumentException("请选择 TTF、OTF 或 TTC 字体")
                val directory = java.io.File(getApplication<Application>().filesDir, "fonts").apply { mkdirs() }
                val destination = java.io.File(directory, "msgothic.ttc")
                val pending = java.io.File(directory, "msgothic.pending")
                pending.writeBytes(bytes)
                if (destination.exists() && !destination.delete()) throw IllegalStateException("无法替换现有字体")
                if (!pending.renameTo(destination)) throw IllegalStateException("字体保存失败")
                setOperation { it.copy(message = "私有字体已导入") }
            }.onFailure { error ->
                setOperation { it.copy(message = error.message ?: "字体导入失败") }
            }
        }
    }

    fun exportDiagnostics(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val count = diagnostics.export(uri)
                setOperation { it.copy(message = "已导出 $count 个诊断文件") }
            }.onFailure { error -> setOperation { it.copy(message = error.message ?: "诊断导出失败") } }
        }
    }

    fun consumeSingleGameMissing() {
        pendingSingleUri.value = null
    }

    fun clearMessage() {
        setOperation { it.copy(message = null) }
    }

    fun showMessage(message: String) {
        setOperation { it.copy(message = message) }
    }

    private suspend fun mergeBatch(batch: ScanBatch, explicitScan: Boolean = false): Int = withContext(Dispatchers.IO) {
        val added = store.upsertGames(batch.games, explicitScan)
        batch.games.forEach { game ->
            val local = batch.metadata[game.id] ?: return@forEach
            coverWrite(game.id) {
                val current = gameById(game.id) ?: return@coverWrite
                val needCover = current.coverPath == null && local.banner != null
                val needIcon = current.iconPath == null && local.icon != null
                if (!needCover && !needIcon) return@coverWrite
                val extracted = runCatching {
                    artwork.extractLocal(game.id, local, needCover, needIcon)
                }.getOrNull() ?: return@coverWrite
                store.updateGame(game.id) {
                    it.copy(
                        coverPath = it.coverPath ?: extracted.coverPath,
                        iconPath = it.iconPath ?: extracted.iconPath,
                        coverOrigin = if (it.coverPath == null && extracted.coverPath != null) {
                            CoverOrigin.LOCAL
                        } else {
                            it.coverOrigin
                        },
                    )
                }
            }
        }
        added
    }

    private fun automaticCoverTargets(): List<GameEntry> = store.games.value.filter {
        it.coverOrigin != CoverOrigin.MANUAL && (it.coverPath == null || it.coverOrigin == CoverOrigin.AUTOMATIC)
    }

    private suspend fun fetchAutomatic(game: GameEntry): CoverFetchOutcome = withContext(Dispatchers.IO) {
        try {
            val settings = store.settings.value
            val productId = TitleNormalizer.productId(game.documentId)
            val titles = listOf(game.displayTitle, game.title).map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val queries = (titles.map { title -> listOfNotNull(title, productId).joinToString(" ") } + listOfNotNull(productId))
                .filter { it.isNotBlank() }.distinct()
            val candidate = queries.firstNotNullOfOrNull { query ->
                covers.bestAutomatic(query, settings.coverPriority, settings.adultProtection)
            } ?: return@withContext CoverFetchOutcome.NO_MATCH
            val bytes = covers.download(candidate.url)
            currentCoroutineContext().ensureActive()
            var saved = false
            coverWrite(game.id) {
                val current = store.games.value.firstOrNull { it.id == game.id } ?: return@coverWrite
                if (current.coverOrigin == CoverOrigin.MANUAL || current.coverPath != game.coverPath ||
                    current.artworkRevision != game.artworkRevision) return@coverWrite
                val path = artwork.saveCover(game.id, bytes) ?: throw IllegalStateException("图片解码或保存失败")
                store.updateGame(game.id) {
                    if (it.coverOrigin == CoverOrigin.MANUAL || it.coverPath != game.coverPath) {
                        it
                    } else {
                        it.copy(coverPath = path, coverSensitive = candidate.sensitive, coverOrigin = CoverOrigin.AUTOMATIC,
                            artworkRevision = it.artworkRevision + 1)
                    }
                }
                saved = true
            }
            if (saved) CoverFetchOutcome.SAVED else CoverFetchOutcome.UNCHANGED
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            CoverFetchOutcome.FAILED
        }
    }

    private fun coverOutcomeSummary(outcomes: List<CoverFetchOutcome>): String {
        if (outcomes.isEmpty()) return ""
        val saved = outcomes.count { it == CoverFetchOutcome.SAVED }
        val unmatched = outcomes.count { it == CoverFetchOutcome.NO_MATCH }
        val failed = outcomes.count { it == CoverFetchOutcome.FAILED }
        return buildString {
            append("；更新 $saved 张封面")
            if (unmatched > 0) append("，$unmatched 个未可靠匹配")
            if (failed > 0) append("，$failed 个下载或连接失败")
            if (saved == 0 && unmatched == 0 && failed == 0) append("，现有封面未改动")
        }
    }

    private fun coverWrite(gameId: String, block: () -> Unit) {
        synchronized(artworkLock) {
            if (gameById(gameId) != null) block()
        }
    }

    private fun setOperation(transform: (OperationState) -> OperationState) {
        operation.update(transform)
    }
}
