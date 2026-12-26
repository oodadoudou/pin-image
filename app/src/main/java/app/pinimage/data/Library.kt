package app.pinimage.data

import android.content.Context
import android.net.Uri
import app.pinimage.float.EpubBookSource
import app.pinimage.float.MediaKind
import app.pinimage.util.BitmapLoader
import app.pinimage.util.PersistentImageStore
import app.pinimage.util.Thumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Brings files into the app and takes them out again. */
class Library(
    private val context: Context,
    private val recent: RecentRepository,
    private val metadata: LibraryMetadataStore,
    private val groups: GroupRepository,
    private val boards: BoardRepository,
    private val pins: FloatingItemRepository,
) {
    /** Makes the app's own copy of a file and gives it a place in the library. Null when the file cannot be read. */
    suspend fun add(uri: String, group: String? = null): Pair<String, MediaKind>? {
        val source = Uri.parse(uri)
        val (name, kind) = withContext(Dispatchers.IO) {
            // A copy that is opened again keeps its first name, not that of the stored file.
            val name = metadata.storedDisplayName(uri) ?: metadata.resolveOriginalName(source)
            name to PersistentImageStore.kindOf(context, source)
        }
        val stable = PersistentImageStore.ensurePersistent(context, uri)
        if (PersistentImageStore.fileOf(context, stable)?.isFile != true) return null
        metadata.put(stable, metadata.storedDisplayName(stable) ?: name, kind)
        if (stable != uri || stable !in recent.items.value) recent.push(stable)
        if (group != null) groups.update { it.move(listOf(stable), group) }
        return stable to kind
    }

    /** Copies that a board or a pin still shows stay on the device. */
    suspend fun remove(uris: Set<String>) {
        recent.replaceAll(recent.items.value.filterNot { it in uris })
        groups.update { it.move(uris, null) }
        val used = boards.boards.value.flatMap { board -> board.objects.map { it.imageUri } } + pins.items.value.map { it.imageUri }
        withContext(Dispatchers.IO) {
            (uris - used.toSet()).forEach { uri ->
                val file = PersistentImageStore.fileOf(context, uri) ?: return@forEach
                EpubBookSource.forget(context, uri)
                BitmapLoader.evict(uri)
                Thumbnails.evict(uri)
                if (file.delete()) metadata.forget(uri)
            }
        }
    }
}
