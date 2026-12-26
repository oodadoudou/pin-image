package app.pinimage.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID

/** Part of the library under a name. A file is in one group at most. */
@Serializable
data class Group(val id: String, val name: String, val uris: List<String> = emptyList())

/** Puts files into the group [target], or into none, and takes them out of the one they were in. */
fun List<Group>.move(uris: Collection<String>, target: String?): List<Group> = map { group ->
    val rest = group.uris.filterNot { it in uris }
    if (group.id == target) group.copy(uris = rest + uris) else group.copy(uris = rest)
}

class GroupRepository(context: Context) {
    private val file = File(context.noBackupFilesDir, "groups.json")
    private val writer = AtomicJsonWriter(file)
    private val _groups = MutableStateFlow(load())
    val groups: StateFlow<List<Group>> = _groups.asStateFlow()

    fun update(transform: (List<Group>) -> List<Group>) {
        val next = transform(_groups.value)
        if (next == _groups.value) return
        _groups.value = next
        writer.write(JsonCodec.json.encodeToString(next))
    }

    /** The group of that name: a new one, or the one there is. */
    fun create(name: String): String {
        val clean = name.trim()
        _groups.value.firstOrNull { it.name == clean }?.let { return it.id }
        val group = Group(UUID.randomUUID().toString(), clean)
        update { it + group }
        return group.id
    }

    fun rename(id: String, name: String) {
        val clean = name.trim()
        if (clean.isNotEmpty()) update { list -> list.map { if (it.id == id) it.copy(name = clean) else it } }
    }

    /** Its files stay in the library. */
    fun delete(id: String) = update { list -> list.filterNot { it.id == id } }

    private fun load(): List<Group> = try {
        JsonCodec.json.decodeFromString(readAtomicText(file))
    } catch (_: Exception) {
        emptyList()
    }
}
