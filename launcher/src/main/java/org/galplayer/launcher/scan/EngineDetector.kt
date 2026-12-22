package org.galplayer.launcher.scan

import android.net.Uri
import org.galplayer.launcher.model.EngineType

data class EngineDetection(
    val engine: EngineType,
    val majiroScore: Int,
    val cs2Score: Int,
    val entisScore: Int = 0,
)

class EngineDetector(private val reader: SafReader) {
    fun detect(tree: Uri, documentId: String): EngineDetection? {
        val children = reader.children(tree, documentId)
        val system = reader.child(children, "system", true)
        val config = reader.child(children, "config", true)
        val patches = reader.child(children, "patches", true)
        val systemChildren = system?.let { runCatching { reader.children(tree, it.id) }.getOrDefault(emptyList()) } ?: emptyList()
        val configChildren = config?.let { runCatching { reader.children(tree, it.id) }.getOrDefault(emptyList()) } ?: emptyList()
        val systemConfigChildren = systemChildren.firstOrNull { it.directory && it.name.equals("config", true) }
            ?.let { runCatching { reader.children(tree, it.id) }.getOrDefault(emptyList()) } ?: emptyList()
        val patchChildren = patches?.let { runCatching { reader.children(tree, it.id) }.getOrDefault(emptyList()) } ?: emptyList()

        var majiroScore = 0
        var cs2Score = 0
        children.filterNot { it.directory }.forEach { file ->
            val name = file.name.lowercase()
            when {
                name.endsWith(".arc") && name != "savedata.arc" && hasArcMagic(file) -> majiroScore += 110
                (name == "majiro-game.json" || name == "majiro.env") -> majiroScore += 100
                name.endsWith(".mjo") && hasMjoMagic(file) -> majiroScore += 105
                name == "cs2-localization.json" || name == "cs2-patches.json" -> cs2Score += 100
                isCs2Startup(name) -> cs2Score += 115
                name == "startup.xml" && hasStartupNodes(file) -> cs2Score += 100
            }
        }
        if (reader.child(patchChildren, "manifest.json", false) != null) majiroScore += 90
        systemChildren.filterNot { it.directory }.forEach { file ->
            if (isCs2Startup(file.name.lowercase())) cs2Score += 115
        }
        if (configChildren.any { !it.directory && it.name.equals("startup.xml", true) && hasStartupNodes(it) }) cs2Score += 100
        if (systemConfigChildren.any { !it.directory && it.name.equals("startup.xml", true) && hasStartupNodes(it) }) cs2Score += 100

        val engine = when {
            majiroScore == 0 && cs2Score == 0 -> {
                if (!hasEntisEntry(tree, children, systemChildren)) return null
                return EngineDetection(EngineType.ENTISGLS, 0, 0, 110)
            }
            majiroScore > cs2Score -> EngineType.MAJIRO
            cs2Score > majiroScore -> EngineType.CATSYSTEM2
            else -> EngineType.CATSYSTEM2
        }
        return EngineDetection(engine, majiroScore, cs2Score)
    }

    // A .csx can also be a C# script. Verify resource headers and keep
    // system/, script/ and Data/ attached to the folder containing the EXE.
    private fun hasEntisEntry(tree: Uri, root: List<SafDocument>, system: List<SafDocument>): Boolean {
        val files = root.filterNot { it.directory }
        if (files.any { it.name.equals("cotopha.xml", true) || it.name.equals("entis-launcher.xml", true) }) return true
        val hasExe = files.any { it.name.endsWith(".exe", true) }
        fun resource(file: SafDocument): Boolean {
            val name = file.name.lowercase()
            if (file.directory || (!name.endsWith(".csx") && !name.endsWith(".noa"))) return false
            val header = runCatching { reader.readBytes(file, 40) }.getOrNull() ?: return false
            if (header.size < 16) return false
            val tag = header.decodeToString(0, 8)
            if (tag == "DirEntry") return name.endsWith(".noa")
            if (tag != "Entis\u001a\u0000\u0000") return false
            if (name.endsWith(".noa")) return header[8] == 0.toByte() && header[9] == 4.toByte() &&
                header[10] == 0.toByte() && header[11] == 2.toByte()
            return header.size >= 34 && header.decodeToString(16, 34) == "Cotopha Image file"
        }
        if (!hasExe) return files.any { it.name.equals("script.noa", true) && resource(it) }
        if (files.any(::resource) || system.any(::resource)) return true
        return root.any { dir ->
            dir.directory && (dir.name.equals("script", true) || dir.name.equals("data", true)) &&
                runCatching { reader.children(tree, dir.id).any(::resource) }.getOrDefault(false)
        }
    }

    private fun hasArcMagic(file: SafDocument): Boolean {
        val bytes = runCatching { reader.readBytes(file, 16) }.getOrNull() ?: return false
        if (bytes.size < 16 || bytes[15] != 0.toByte()) return false
        val header = bytes.copyOfRange(0, 15).toString(Charsets.US_ASCII)
        return header == "MajiroArcV1.000" || header == "MajiroArcV2.000" || header == "MajiroArcV3.000"
    }

    private fun hasMjoMagic(file: SafDocument): Boolean {
        val bytes = runCatching { reader.readBytes(file, 10) }.getOrNull() ?: return false
        val header = bytes.toString(Charsets.US_ASCII)
        return header == "MajiroObjX" || header == "MajiroObjV"
    }

    private fun hasStartupNodes(file: SafDocument): Boolean {
        val text = runCatching { reader.readText(file) }.getOrNull() ?: return false
        return Regex("<(?:APP|SCRIPT)(?:\\s|>)", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    companion object {
        fun isCs2Startup(name: String): Boolean =
            name == "kcs.int" || name == "main.kcs" || name == "start.kcs" || name == "startup.kcs"
    }
}
