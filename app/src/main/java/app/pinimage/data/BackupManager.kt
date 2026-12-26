package app.pinimage.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import app.pinimage.float.MediaKind
import app.pinimage.util.PersistentImageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

sealed interface BackupState {
    data object Idle : BackupState
    data class Working(val progress: Float) : BackupState
    data class Saved(val files: Int) : BackupState
    data class Restored(val files: Int) : BackupState
    data class Failed(val saving: Boolean, val problem: BackupProblem) : BackupState
}

/** Saves the library, its groups and the boards to one file, and adds such a file to what is here. */
class BackupManager(private val context: Context, private val container: AppContainer) {
    private val scope: CoroutineScope get() = container.scope
    private val progress = PdfReadingProgressStore(context)
    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    fun save(target: Uri) = run(saving = true) {
        withContext(Dispatchers.IO) {
            val index = collect()
            if (isNew(target)) saveNew(index, target) else replace(index, target)
            BackupState.Saved(index.files.size)
        }
    }

    private fun isNew(target: Uri): Boolean =
        runCatching { context.contentResolver.openFileDescriptor(target, "r")?.use { it.statSize == 0L } }.getOrNull() == true

    private fun saveNew(index: BackupIndex, target: Uri) = try {
        write(index, open(target))
    } catch (error: Exception) {
        // Half a backup would look like a whole one.
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
        throw error
    }

    /** An older backup is only written over once the new one is complete. */
    private fun replace(index: BackupIndex, target: Uri) {
        val whole = File(context.cacheDir, "backup.zip")
        try {
            write(index, whole.outputStream())
            open(target).use { output -> whole.inputStream().use { it.copyTo(output) } }
        } finally {
            whole.delete()
        }
    }

    private fun open(target: Uri) = context.contentResolver.openOutputStream(target, "wt") ?: throw BackupException(BackupProblem.Unreadable)

    private fun write(index: BackupIndex, output: java.io.OutputStream) =
        BackupArchive.write(output, index, { File(PersistentImageStore.directory(context), it) }) { _state.value = BackupState.Working(it) }

    fun restore(source: Uri) = run(saving = false) {
        val folder = File(context.cacheDir, "restore")
        try {
            val (index, addresses) = withContext(Dispatchers.IO) {
                folder.deleteRecursively()
                folder.mkdirs()
                val input = context.contentResolver.openInputStream(source) ?: throw BackupException(BackupProblem.Unreadable)
                val index = BackupArchive.read(input, folder) { _state.value = BackupState.Working(it) }
                // Nothing here has been touched before this point.
                index to index.files.associate { it.name to keep(File(folder, it.name)) }
            }
            merge(index, addresses)
            BackupState.Restored(index.files.size)
        } finally {
            withContext(Dispatchers.IO) { folder.deleteRecursively() }
        }
    }

    private fun run(saving: Boolean, work: suspend () -> BackupState) {
        if (_state.value is BackupState.Working) return
        _state.value = BackupState.Working(0f)
        container.updater.workOpened()
        scope.launch {
            _state.value = try {
                work()
            } catch (error: Exception) {
                Log.w("PinImage", "Backup failed", error)
                BackupState.Failed(saving, (error as? BackupException)?.problem ?: BackupProblem.Unreadable)
            }
            container.updater.workClosed()
        }
    }

    private fun collect(): BackupIndex {
        val pinned = container.floatingItems.items.value.map { it.imageUri }
        val boards = container.boards.boards.value
        val files = (container.recent.items.value + pinned + boards.flatMap { board -> board.objects.map { it.imageUri } }).distinct()
            .mapNotNull { uri -> PersistentImageStore.fileOf(context, uri)?.takeIf { it.isFile }?.let { uri to it } }
            .distinctBy { it.second.name }
        val names = files.associate { (uri, file) -> uri to file.name }
        return BackupIndex(
            files = files.map { (uri, file) ->
                val kind = container.libraryMetadata.mediaKind(uri) ?: PersistentImageStore.kindOf(context, Uri.parse(uri))
                BackupFile(file.name, file.length(), container.libraryMetadata.displayName(uri), kind, if (kind == MediaKind.Image) null else progress.get(uri))
            },
            library = (container.recent.items.value + pinned).mapNotNull(names::get).distinct(),
            groups = container.groups.groups.value.map { group -> group.copy(uris = group.uris.mapNotNull(names::get)) },
            boards = boards.map { board -> board.copy(objects = board.objects.map { it.copy(imageUri = names[it.imageUri] ?: it.imageUri) }) },
        )
    }

    /** Moves an unpacked file to its place. Names are unique, so the same name with the same content is the same file. */
    private fun keep(file: File): String {
        val place = File(PersistentImageStore.directory(context), file.name)
        val target = when {
            !place.exists() -> place
            same(file, place) -> return Uri.fromFile(place).toString()
            else -> PersistentImageStore.createFile(context, file.name.substringBefore('_').take(12), file.extension)
        }
        if (!file.renameTo(target)) file.copyTo(target)
        return Uri.fromFile(target).toString()
    }

    private fun same(one: File, other: File): Boolean = one.length() == other.length() && one.inputStream().buffered().use { a -> other.inputStream().buffered().use { b -> sameBytes(a, b) } }

    private fun sameBytes(one: java.io.InputStream, other: java.io.InputStream): Boolean {
        while (true) {
            val byte = one.read()
            if (byte != other.read()) return false
            if (byte < 0) return true
        }
    }

    private fun merge(index: BackupIndex, addresses: Map<String, String>) {
        index.files.forEach { file ->
            val uri = addresses.getValue(file.name)
            if (container.libraryMetadata.storedDisplayName(uri) == null) container.libraryMetadata.put(uri, file.title, file.kind)
            if (file.reading != null && progress.get(uri) == null) progress.put(uri, file.reading)
        }
        fun here(names: List<String>) = names.mapNotNull(addresses::get)
        container.recent.replaceAll(mergeLibrary(container.recent.items.value, here(index.library)))
        container.groups.update { mergeGroups(it, index.groups.map { group -> group.copy(uris = here(group.uris)) }) }
        val boards = index.boards.map { board -> board.copy(objects = board.objects.map { it.copy(imageUri = addresses[it.imageUri] ?: it.imageUri) }) }
        container.boards.replaceAll(mergeBoards(container.boards.boards.value, boards) { UUID.randomUUID().toString() })
    }
}
