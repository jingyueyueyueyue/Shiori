package org.galplayer.launcher.scan

import android.content.ContentResolver
import android.net.Uri
import org.galplayer.launcher.model.EngineType
import org.galplayer.launcher.model.GameEntry
import org.json.JSONObject

/** Inspect declarations only when the user opens the game sheet. The engines own mounting. */
internal fun patchStatus(resolver: ContentResolver, game: GameEntry, engine: EngineType): String? {
    if (engine == EngineType.ENTISGLS) return null
    val reader = SafReader(resolver).forOperation()
    val tree = Uri.parse(game.treeUri)
    val root = game.documentId
    fun find(path: String) = reader.resolveRelative(tree, root, path)
    fun manifest(file: SafDocument): JSONObject {
        val raw = reader.readBytes(file, 65537)
        require(raw.size <= 65536) { "${file.name} 超过 64 KiB" }
        return JSONObject(raw.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
    }
    return try {
        if (engine == EngineType.MAJIRO) {
            val file = find("patches/manifest.json")
            if (file != null) {
                val data = manifest(file)
                val archives = data.optJSONArray("archives")
                val layers = data.optJSONArray("script_layers")
                val paths = buildList {
                    for (i in 0 until (archives?.length() ?: 0)) add(archives!!.getString(i))
                    for (i in 0 until (layers?.length() ?: 0)) add(layers!!.getJSONObject(i).getString("directory"))
                    data.optJSONObject("text_adapter")?.optString("path")?.takeIf { it.isNotBlank() }?.let(::add)
                    data.optString("raw_metadata").takeIf { it.isNotBlank() }?.let(::add)
                }
                val missing = paths.take(260).firstOrNull { find(it) == null }
                if (missing != null) return "Majiro 补丁缺少 $missing"
                "Majiro 清单 v${data.getInt("schema")} · ${layers?.length() ?: 0} 个脚本层 · ${archives?.length() ?: 0} 个封包"
            } else {
                val ini = find("hook.ini") ?: return null
                val text = reader.readText(ini)
                if (!text.contains("FONTCHANGER.dll", true)) return null
                val font = Regex("""(?im)^\s*FONTFILENAME\s*=\s*([^\r\n]+)""").find(text)
                    ?.groupValues?.get(1)?.trim()?.trim('"')
                if (font.isNullOrBlank() || find(font) == null) "FONTCHANGER 补丁缺少配套 TTF 字体"
                else "FONTCHANGER · $font。请使用自动或本地汉化模式。"
            }
        } else {
            val names = listOf("cs2-patches.json", "cs2-localization.json")
            val prefix = if (names.any { find(it) != null }) "" else "system/"
            val files = names.mapNotNull { find(prefix + it) }
            if (files.isEmpty()) {
                if (find("uif_config.json") != null || find("system/uif_config.json") != null) "检测到 UIF 替字配置" else null
            } else {
                val encodings = linkedSetOf<String>()
                val archives = linkedSetOf<String>()
                for (file in files) {
                    val data = manifest(file)
                    for (field in listOf("patches", "routes")) {
                        val rows = data.optJSONArray(field) ?: continue
                        for (i in 0 until minOf(rows.length(), 256)) {
                            val row = rows.getJSONObject(i)
                            val path = row.getString("archive")
                            if (find(prefix + path) == null) return "${file.name} 缺少 $path"
                            archives.add(path)
                            val encoding = row.optString("scene_encoding")
                            if (encoding.isNotBlank()) {
                                if (encoding !in listOf("cp932", "gbk", "utf8")) return "$path 的编码请使用 cp932、gbk 或 utf8"
                                encodings.add(encoding)
                            }
                        }
                    }
                }
                listOf("CS2 补丁 · ${archives.size} 个封包", encodings.joinToString(" / "),
                    if (files.size > 1) "新版清单优先" else "").filter { it.isNotBlank() }.joinToString(" · ")
            }
        }
    } catch (error: Exception) {
        "补丁检查失败 · ${error.message?.take(100) ?: "请检查目录授权和清单格式"}"
    }
}
