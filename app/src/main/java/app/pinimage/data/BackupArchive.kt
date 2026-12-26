package app.pinimage.data

import app.pinimage.board.Board
import app.pinimage.float.ContentTransform
import app.pinimage.float.MediaKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class BackupFile(val name: String, val size: Long, val title: String, val kind: MediaKind, val reading: ContentTransform? = null)

/** What a backup holds. Everywhere in it a file goes by its plain name: its address differs from device to device. */
@Serializable
data class BackupIndex(
    val format: Int = BackupArchive.FORMAT,
    val files: List<BackupFile>,
    val library: List<String>,
    val groups: List<Group>,
    val boards: List<Board>,
)

enum class BackupProblem { NotABackup, Damaged, NewerVersion, NoSpace, Unreadable }

class BackupException(val problem: BackupProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/** An ordinary zip: a list first, then the files as they are. */
object BackupArchive {
    const val FORMAT = 1
    private const val INDEX = "pinimage.json"
    private const val FOLDER = "files/"
    private const val MAX_INDEX_BYTES = 8 * 1024 * 1024
    private val safeName = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")

    fun write(output: OutputStream, index: BackupIndex, fileOf: (String) -> File, onProgress: (Float) -> Unit) {
        val progress = Progress(index.files.sumOf { it.size }, onProgress)
        ZipOutputStream(output.buffered()).use { zip ->
            // Pictures are compressed already.
            zip.setLevel(Deflater.NO_COMPRESSION)
            zip.putNextEntry(ZipEntry(INDEX))
            zip.write(JsonCodec.json.encodeToString(index).toByteArray())
            zip.closeEntry()
            index.files.forEach { entry ->
                zip.putNextEntry(ZipEntry(FOLDER + entry.name))
                fileOf(entry.name).inputStream().use { copy(it, zip, progress) }
                zip.closeEntry()
            }
        }
    }

    /** Unpacks into [folder] and gives the list, only if every file in it arrived whole. */
    fun read(input: InputStream, folder: File, onProgress: (Float) -> Unit): BackupIndex = ZipInputStream(input.buffered()).use { zip ->
        val index = readIndex(zip)
        val awaited = index.files.associateBy { it.name }
        if (index.files.sumOf { it.size } > folder.usableSpace - SPARE_BYTES) throw BackupException(BackupProblem.NoSpace)
        val progress = Progress(index.files.sumOf { it.size }, onProgress)
        val arrived = mutableSetOf<String>()
        try {
            generateSequence { zip.nextEntry }.forEach { entry ->
                val file = awaited[entry.name.removePrefix(FOLDER)] ?: return@forEach
                val target = File(folder, file.name)
                target.outputStream().use { copy(zip, it, progress, limit = file.size) }
                if (target.length() == file.size) arrived += file.name
            }
        } catch (error: java.util.zip.ZipException) {
            throw BackupException(BackupProblem.Damaged, error)
        } catch (error: java.io.EOFException) {
            throw BackupException(BackupProblem.Damaged, error)
        }
        if (arrived != awaited.keys) throw BackupException(BackupProblem.Damaged)
        index
    }

    private fun readIndex(zip: ZipInputStream): BackupIndex {
        val first = try { zip.nextEntry } catch (_: java.util.zip.ZipException) { null }
        if (first?.name != INDEX) throw BackupException(BackupProblem.NotABackup)
        val index = try {
            val bytes = java.io.ByteArrayOutputStream()
            copy(zip, bytes, null, MAX_INDEX_BYTES.toLong())
            JsonCodec.json.decodeFromString<BackupIndex>(bytes.toString("UTF-8"))
        } catch (error: Exception) {
            throw BackupException(BackupProblem.Damaged, error)
        }
        if (index.format > FORMAT) throw BackupException(BackupProblem.NewerVersion)
        if (index.files.any { !safeName.matches(it.name) || it.size < 0 }) throw BackupException(BackupProblem.Damaged)
        return index
    }

    private class Progress(private val total: Long, private val report: (Float) -> Unit) {
        private var done = 0L
        private var shown = -1

        fun add(bytes: Int) {
            done += bytes
            val percent = if (total == 0L) 100 else (done * 100 / total).toInt().coerceAtMost(100)
            if (percent != shown) report(percent / 100f)
            shown = percent
        }
    }

    private fun copy(from: InputStream, to: OutputStream, progress: Progress?, limit: Long = Long.MAX_VALUE) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = from.read(buffer)
            if (count < 0) return
            total += count
            if (total > limit) throw BackupException(BackupProblem.Damaged)
            to.write(buffer, 0, count)
            progress?.add(count)
        }
    }

    private const val SPARE_BYTES = 50L * 1024 * 1024
}

/** What was here stays as it is; what the backup has besides is added. */
fun mergeLibrary(here: List<String>, incoming: List<String>): List<String> = (here + incoming).distinct()

fun mergeGroups(here: List<Group>, incoming: List<Group>): List<Group> {
    val placed = here.flatMap { it.uris }.toSet()
    return incoming.fold(here) { groups, group ->
        val added = group.uris.filterNot { it in placed }
        val same = groups.firstOrNull { it.name == group.name }
        when {
            same != null -> groups.map { if (it.id == same.id) it.copy(uris = (it.uris + added).distinct()) else it }
            groups.any { it.id == group.id } -> groups.map { if (it.id == group.id) it.copy(uris = (it.uris + added).distinct()) else it }
            else -> groups + group.copy(uris = added)
        }
    }
}

/** A board that was changed since the backup keeps its changes, and the older one comes back beside it. */
fun mergeBoards(here: List<Board>, incoming: List<Board>, newId: () -> String): List<Board> = incoming.fold(here) { boards, board ->
    when {
        boards.any { it.copy(id = board.id) == board } -> boards
        boards.any { it.id == board.id } -> boards + board.copy(id = newId())
        else -> boards + board
    }
}
