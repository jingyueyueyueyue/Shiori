package org.galplayer.launcher.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import org.galplayer.launcher.model.EngineType

/** The two roots belong to one game. Native files keep their PC names in either location. */
class SaveLocations(
    val internal: File,
    val external: File,
    private val engine: EngineType,
) {
    data class Plan(
        val toGame: Boolean,
        val names: List<String>,
        val conflicts: List<String>,
        val bytes: Long,
        internal val fingerprints: Map<String, Pair<String, String?>>,
    )

    companion object {
        private val cs2 = Regex("""(?:save(?:gen|\d+)\.dat|slot_\d+\.cs2save|simulator-achievements\.dat|setup\.xml|soundconf\.(?:xml|override))""")
        private val native = Regex("""majiro_(?:\d+\.sav|(?:system|readmark)\.mss)""")
        private val player = Regex("""(?:original/)?(?:index(?:_[0-9a-f]{64})?\.mjs|[0-9a-f]{64}\.mjb|thumb_[a-z0-9_-]+\.png|script-files/.+)""")

        fun gameDirectory(root: File, engine: EngineType, localText: Boolean): File {
            val candidates = when {
                engine == EngineType.CATSYSTEM2 -> listOf("save", "savedata", "save_chs")
                localText -> listOf("save_chs", "savedata", "save")
                else -> listOf("savedata", "save", "save_chs")
            }
            val directories = root.listFiles()?.filter { f ->
                f.isDirectory && candidates.any { it.equals(f.name, ignoreCase = true) }
            } ?: error("游戏目录不可读")
            val ordered = candidates.mapNotNull { name ->
                val matching = directories.filter { it.name.equals(name, ignoreCase = true) }
                require(matching.size <= 1) { "存在同名存档目录，请先统一大小写" }
                matching.singleOrNull()
            }
            for (folder in ordered) require(folder.canonicalFile == folder.absoluteFile) { "存档目录不能是链接" }
            val selected = ordered.firstOrNull { dir ->
                dir.list()?.any {
                    val name = it.lowercase(Locale.ROOT)
                    if (engine == EngineType.CATSYSTEM2) cs2.matches(name) && name.startsWith("save")
                    else native.matches(name) || name == "shiori"
                } == true
            } ?: ordered.firstOrNull() ?: File(root, candidates.first { it != "save_chs" })
            require(selected.canonicalFile.parentFile == root.canonicalFile) { "存档目录超出游戏范围" }
            return selected
        }

        private fun digest(file: File): String {
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    hash.update(buffer, 0, n)
                }
            }
            return hash.digest().joinToString("") { "%02x".format(it) }
        }
    }

    fun gameData(): File = if (engine == EngineType.MAJIRO) File(external, "Shiori/${internal.name}") else external

    private fun files(root: File): Map<String, File> {
        val result = linkedMapOf<String, File>()
        fun add(name: String, file: File) {
            require(file.canonicalFile == file.absoluteFile && file.isFile) { "存档文件无效，$name" }
            require(result.put(name, file) == null) { "存档文件大小写重复，$name" }
        }
        if (!root.exists()) return result
        val direct = root.listFiles() ?: error("存档目录无法读取")
        for (file in direct) {
            val name = file.name.lowercase(Locale.ROOT)
            if (engine == EngineType.CATSYSTEM2 && cs2.matches(name) || engine == EngineType.MAJIRO && native.matches(name)) {
                add(name, file)
            }
        }
        if (engine == EngineType.MAJIRO) {
            val data = if (root == internal) internal else gameData()
            if (data.exists()) data.walkTopDown().onEnter { directory ->
                require(directory.canonicalFile == directory.absoluteFile) { "存档目录不能是链接" }
                directory == data || !directory.name.startsWith(".shiori-")
            }.onFail { _, error -> throw error }.forEach { file ->
                val relative = file.relativeTo(data).invariantSeparatorsPath
                if (file.isFile && player.matches(relative.lowercase(Locale.ROOT))) add(relative, file)
            }
        }
        return result
    }

    private fun target(root: File, name: String): File {
        val folder = if (root != internal && engine == EngineType.MAJIRO && !native.matches(name)) gameData() else root
        val file = File(folder, name)
        require(file.canonicalFile == file.absoluteFile && file.toPath().startsWith(root.toPath())) { "存档路径无效" }
        return file
    }

    private fun recover(root: File) {
        val transaction = File(root, ".shiori-transfer")
        if (!transaction.exists()) return
        require(transaction.canonicalFile == transaction.absoluteFile && transaction.isDirectory) { "迁移目录无效" }
        val journal = File(transaction, "journal")
        if (journal.isFile) {
            val active = files(root)
            for (name in journal.readLines().asReversed()) {
                require(name.isNotBlank() && name.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "迁移记录无效" }
                require(if (engine == EngineType.CATSYSTEM2) cs2.matches(name)
                        else native.matches(name) || player.matches(name.lowercase(Locale.ROOT))) { "迁移记录不属于当前引擎" }
                val previous = File(transaction, "previous/$name")
                val staged = File(transaction, "new/$name")
                val dest = active[name] ?: target(root, name)
                if (previous.isFile) {
                    check(previous.canonicalFile == previous.absoluteFile)
                    val rollback = File(transaction, "rollback")
                    previous.copyTo(rollback, overwrite = true)
                    Files.move(rollback.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } else if (!staged.exists() && dest.exists()) {
                    check(dest.renameTo(staged)) { "迁移回退失败" }
                }
            }
        }
        require(transaction.renameTo(File(root, ".shiori-interrupted-${System.currentTimeMillis()}"))) { "迁移恢复失败" }
    }

    fun recoverSelected(useGame: Boolean) {
        recover(if (useGame) external else internal)
    }

    fun preview(toGame: Boolean): Plan {
        recover(internal)
        recover(external)
        val source = files(if (toGame) internal else external)
        val current = files(if (toGame) external else internal)
        val changed = linkedMapOf<String, Pair<String, String?>>()
        var bytes = 0L
        for ((key, file) in source) {
            val dest = current[key]
            val before = dest?.let { digest(it) }
            val incoming = digest(file)
            if (before == incoming) continue
            changed[key] = incoming to before
            bytes += file.length()
        }
        return Plan(toGame, changed.keys.toList(), changed.filterValues { it.second != null }.keys.toList(), bytes, changed)
    }

    fun migrate(plan: Plan) {
        require(plan == preview(plan.toGame)) { "存档发生变化，请重新检查" }
        if (plan.names.isEmpty()) return
        val source = files(if (plan.toGame) internal else external)
        val root = if (plan.toGame) external else internal
        val current = files(root)
        require(root.isDirectory || root.mkdirs()) { "无法创建目标目录" }
        val transfer = File(root, ".shiori-transfer")
        check(transfer.mkdir()) { "已有迁移正在执行" }
        try {
            val ordered = plan.names.sortedBy { it.endsWith(".mjs") }
            for (name in ordered) {
                val staged = File(transfer, "new/$name")
                require('\n' !in name && '\r' !in name && staged.canonicalFile == staged.absoluteFile)
                val original = source.getValue(name)
                original.copyTo(staged)
                check(digest(staged) == plan.fingerprints.getValue(name).first) { "迁移校验失败，$name" }
                staged.setLastModified(original.lastModified())
            }
            val journal = File(transfer, "journal")
            val pending = File(transfer, "plan")
            pending.outputStream().use {
                it.write(ordered.joinToString("\n").toByteArray())
                it.fd.sync()
            }
            check(pending.renameTo(journal))
            for (name in ordered) {
                val dest = current[name] ?: target(root, name)
                dest.parentFile?.mkdirs()
                if (dest.exists()) {
                    require(digest(dest) == plan.fingerprints.getValue(name).second) { "目标存档已变化" }
                    val previous = File(transfer, "previous/$name")
                    previous.parentFile?.mkdirs()
                    check(dest.renameTo(previous)) { "无法保留旧存档，$name" }
                }
                check(File(transfer, "new/$name").renameTo(dest)) { "无法写入存档，$name" }
            }
            check(transfer.renameTo(File(root, ".shiori-backup-${System.currentTimeMillis()}")))
        } catch (error: Exception) {
            recover(root)
            throw error
        }
    }
}
