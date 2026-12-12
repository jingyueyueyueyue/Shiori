package org.galplayer.launcher.scan

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.ByteArrayOutputStream
import java.io.IOException

data class SafDocument(
    val tree: Uri,
    val id: String,
    val name: String,
    val directory: Boolean,
) {
    val uri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, id)
}

class SafReader private constructor(
    private val resolver: ContentResolver,
    private val listings: DirectoryListings?,
) {
    constructor(resolver: ContentResolver) : this(resolver, null)

    /** A fresh bounded snapshot for one sequential scan/check, never shared across refreshes. */
    fun forOperation(): SafReader = SafReader(resolver, DirectoryListings())

    /** null means access/provider failure, so a temporary outage cannot erase a library entry. */
    fun directoryExists(tree: Uri, documentId: String): Boolean? {
        // ExternalStorageProvider may reject a missing child URI before query
        // reaches it. An accessible parent's listing establishes absence too.
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return null
        val parentId = documentId.substringBeforeLast('/', "")
        if (parentId == rootId || parentId.startsWith("$rootId/")) {
            try {
                return children(tree, parentId).firstOrNull { it.id == documentId }?.directory ?: false
            } catch (_: Exception) {
                // Preserve the entry if neither the parent nor target is readable.
            }
        }
        return try {
            val document = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)
            resolver.query(document, PROJECTION, null, null, null)?.use { cursor ->
                if (cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
                    cursor.extras.containsKey(DocumentsContract.EXTRA_ERROR)) return null
                cursor.moveToFirst() && cursor.getString(cursor.getColumnIndexOrThrow(
                    DocumentsContract.Document.COLUMN_MIME_TYPE)) == DocumentsContract.Document.MIME_TYPE_DIR
            }
        } catch (_: java.io.FileNotFoundException) {
            false
        } catch (_: Exception) {
            null
        }
    }

    fun children(tree: Uri, documentId: String): List<SafDocument> {
        val key = tree.toString() to documentId
        listings?.get(key)?.let { return it }
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val result = mutableListOf<SafDocument>()
        resolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
            if (cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
                cursor.extras.containsKey(DocumentsContract.EXTRA_ERROR)) throw IOException("目录列表尚未完整加载")
            val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val id = cursor.getString(idColumn) ?: continue
                val name = cursor.getString(nameColumn) ?: continue
                if (name == "." || name == ".." || name.contains('/') || name.contains('\\') || name.indexOf('\u0000') >= 0) continue
                result += SafDocument(
                    tree = tree,
                    id = id,
                    name = name,
                    directory = cursor.getString(mimeColumn) == DocumentsContract.Document.MIME_TYPE_DIR,
                )
            }
        } ?: throw IOException("无法读取目录")
        val sorted = result.sortedWith(compareBy<SafDocument> { it.name.lowercase() }.thenBy { it.id })
        // Only successful provider reads are reusable; transient failures remain retryable.
        listings?.put(key, sorted)
        return sorted
    }

    fun readBytes(document: SafDocument, maximumBytes: Int): ByteArray {
        resolver.openInputStream(document.uri)?.use { input ->
            val output = ByteArrayOutputStream(minOf(maximumBytes, 16 * 1024))
            val buffer = ByteArray(8192)
            while (output.size() < maximumBytes) {
                val count = input.read(buffer, 0, minOf(buffer.size, maximumBytes - output.size()))
                if (count < 0) break
                if (count == 0) continue
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
        throw IOException("无法读取文件：${document.name}")
    }

    fun readText(document: SafDocument, maximumBytes: Int = 64 * 1024): String {
        val bytes = readBytes(document, maximumBytes)
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return bytes.copyOfRange(3, bytes.size).toString(Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return bytes.copyOfRange(2, bytes.size).toString(Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return bytes.copyOfRange(2, bytes.size).toString(Charsets.UTF_16BE)
        }
        val header = bytes.copyOf(minOf(256, bytes.size)).toString(Charsets.ISO_8859_1)
        val declared = Regex("encoding\\s*=\\s*['\"]([^'\"]+)['\"]", RegexOption.IGNORE_CASE)
            .find(header)?.groupValues?.get(1)
        val charsets = buildList {
            declared?.let { add(it) }
            add("UTF-8")
            add("Shift_JIS")
            add("GB18030")
        }.distinctBy { it.lowercase().replace('_', '-') }
        for (name in charsets) {
            val normalized = when (name.lowercase().replace('_', '-')) {
                "shift-jis", "shiftjis", "windows-31j", "cp932", "ms932" -> "Shift_JIS"
                "gbk", "gb2312", "gb18030" -> "GB18030"
                else -> name
            }
            try {
                val charset = java.nio.charset.Charset.forName(normalized)
                return charset.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            } catch (_: Exception) {
                continue
            }
        }
        return bytes.toString(Charsets.UTF_8)
    }

    fun child(children: List<SafDocument>, name: String, directory: Boolean? = null): SafDocument? =
        children.firstOrNull { it.name.equals(name, true) && (directory == null || it.directory == directory) }

    fun resolveRelative(tree: Uri, rootDocumentId: String, relative: String): SafDocument? {
        val normalized = relative.replace('\\', '/').trim().trimStart('.')
        if (normalized.isBlank() || normalized.startsWith('/') || Regex("^[A-Za-z]:").containsMatchIn(normalized)) return null
        val segments = normalized.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty() || segments.any { it == ".." || it == "." }) return null
        var documentId = rootDocumentId
        var current: SafDocument? = null
        for ((index, segment) in segments.withIndex()) {
            current = child(children(tree, documentId), segment) ?: return null
            if (index < segments.lastIndex && !current.directory) return null
            documentId = current.id
        }
        return current
    }

    private class DirectoryListings {
        private val entries = LinkedHashMap<Pair<String, String>, List<SafDocument>>(16, .75f, true)
        private var documentCount = 0

        operator fun get(key: Pair<String, String>): List<SafDocument>? = entries[key]

        fun put(key: Pair<String, String>, documents: List<SafDocument>) {
            // Huge flat folders may contain tens of thousands of files; do not retain them.
            if (documents.size > MAX_DOCUMENTS) return
            entries.remove(key)?.let { documentCount -= it.size }
            val oldest = entries.entries.iterator()
            while (oldest.hasNext() && (entries.size >= MAX_DIRECTORIES || documentCount + documents.size > MAX_DOCUMENTS)) {
                documentCount -= oldest.next().value.size
                oldest.remove()
            }
            entries[key] = documents
            documentCount += documents.size
        }

        private companion object {
            const val MAX_DIRECTORIES = 128
            const val MAX_DOCUMENTS = 16_384
        }
    }

    private companion object {
        val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
    }
}
