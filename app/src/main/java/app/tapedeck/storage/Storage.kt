package app.tapedeck.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream

class StorageException(message: String) : Exception(message)

data class StorageRoot(val uri: String, val name: String)

data class StoredFile(val uri: String, val name: String)

class Storage(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val rootState = MutableStateFlow<StorageRoot?>(null)

    val root: StateFlow<StorageRoot?> = rootState.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        rootState.value = loadRoot()
    }

    suspend fun setRoot(treeUri: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        prefs.edit().putString(KEY_ROOT, treeUri.toString()).apply()
        rootState.value = loadRoot()
    }

    fun ensureDir(path: List<String>): DocumentFile {
        var dir = rootDocument()
        for (segment in path) {
            val existing = dir.findFile(segment)
            dir = if (existing != null && existing.isDirectory) {
                existing
            } else {
                dir.createDirectory(segment) ?: throw StorageException("Не вдалося створити теку «$segment»")
            }
        }
        return dir
    }

    fun findDir(path: List<String>): DocumentFile? {
        var dir = rootDocument()
        for (segment in path) {
            val child = dir.findFile(segment)
            if (child == null || !child.isDirectory) return null
            dir = child
        }
        return dir
    }

    fun store(
        dir: DocumentFile,
        source: File,
        fileName: String,
        overwrite: Boolean,
        onProgress: (percent: Float) -> Unit = {},
    ): StoredFile {
        val existing = listChildren(dir)
        val finalName = if (overwrite) {
            existing[fileName]?.let { deleteFile(it.toString()) }
            fileName
        } else {
            Naming.uniqueFileName(fileName, existing.keys)
        }
        val target = dir.createFile(FileTypes.mimeFor(finalName), finalName)
            ?: throw StorageException("Не вдалося створити файл у вибраній теці")
        val output = try {
            context.contentResolver.openOutputStream(target.uri)
        } catch (e: Exception) {
            null
        }
        if (output == null) {
            target.delete()
            throw StorageException("Не вдалося відкрити файл для запису")
        }
        try {
            output.use { out -> source.inputStream().use { input -> copyWithProgress(input, out, source.length(), onProgress) } }
        } catch (e: Exception) {
            target.delete()
            throw StorageException("Не вдалося скопіювати файл: ${e.message.orEmpty()}")
        }
        return StoredFile(target.uri.toString(), target.name ?: finalName)
    }

    private fun copyWithProgress(input: InputStream, out: OutputStream, total: Long, onProgress: (Float) -> Unit) {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var copied = 0L
        var reported = -1
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            copied += read
            val percent = if (total > 0) (copied * 100 / total).toInt() else 0
            if (percent != reported) {
                reported = percent
                onProgress(percent.toFloat())
            }
        }
    }

    // A file that is already gone counts as deleted so its row can still be cleaned up.
    fun deleteFile(uri: String): Boolean = try {
        val file = DocumentFile.fromSingleUri(context, Uri.parse(uri))
        file != null && (!file.exists() || file.delete())
    } catch (e: Exception) {
        false
    }

    fun deleteBookFolder(folderName: String): Boolean = try {
        findDir(listOf(Naming.AUDIOBOOKS_DIR, folderName))?.delete() == true
    } catch (e: Exception) {
        false
    }

    fun applyRenames(folderName: String, plan: List<Rename>): Map<Long, StoredFile> {
        if (plan.isEmpty()) return emptyMap()
        val dir = findDir(listOf(Naming.AUDIOBOOKS_DIR, folderName)) ?: return emptyMap()
        val byName = listChildren(dir)
        val staged = plan.mapNotNull { rename ->
            val source = byName[rename.from] ?: return@mapNotNull null
            val temp = renameDocument(source, rename.temp) ?: return@mapNotNull null
            rename to temp
        }
        val results = mutableMapOf<Long, StoredFile>()
        for ((rename, temp) in staged) {
            val moved = renameDocument(temp, rename.to)
            results[rename.id] = if (moved != null) {
                StoredFile(moved.toString(), displayName(moved) ?: rename.to)
            } else {
                val restored = renameDocument(temp, rename.from)
                if (restored != null) {
                    StoredFile(restored.toString(), displayName(restored) ?: rename.from)
                } else {
                    StoredFile(temp.toString(), rename.temp)
                }
            }
        }
        return results
    }

    private fun displayName(uri: Uri): String? = DocumentFile.fromSingleUri(context, uri)?.name

    private fun renameDocument(uri: Uri, newName: String): Uri? = try {
        DocumentsContract.renameDocument(context.contentResolver, uri, newName)
    } catch (e: Exception) {
        null
    }

    // One provider query instead of a per-name scan; DocumentFile.findFile/listFiles are O(n) round trips.
    private fun listChildren(dir: DocumentFile): Map<String, Uri> {
        val stored = prefs.getString(KEY_ROOT, null) ?: throw StorageException("Не вибрано теку для завантажень")
        val tree = Uri.parse(stored)
        val parentId = DocumentsContract.getDocumentId(dir.uri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val children = LinkedHashMap<String, Uri>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val name = cursor.getString(1)
                if (id != null && name != null) {
                    children[name] = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                }
            }
        }
        return children
    }

    private fun loadRoot(): StorageRoot? {
        val stored = prefs.getString(KEY_ROOT, null) ?: return null
        val uri = Uri.parse(stored)
        val granted = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
        if (!granted) return null
        val document = DocumentFile.fromTreeUri(context, uri) ?: return null
        if (!document.canWrite()) return null
        return StorageRoot(stored, document.name ?: stored)
    }

    private fun rootDocument(): DocumentFile {
        val stored = prefs.getString(KEY_ROOT, null)
            ?: throw StorageException("Не вибрано теку для завантажень")
        val document = DocumentFile.fromTreeUri(context, Uri.parse(stored))
        if (document == null || !document.canWrite()) {
            throw StorageException("Доступ до теки для завантажень втрачено")
        }
        return document
    }

    private companion object {
        const val PREFS = "tapedeck"
        const val KEY_ROOT = "root_uri"
        const val COPY_BUFFER_BYTES = 64 * 1024
    }
}
