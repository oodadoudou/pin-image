package app.pinimage.data

import app.pinimage.board.Board
import app.pinimage.board.BoardObject
import app.pinimage.float.ContentTransform
import app.pinimage.float.MediaKind
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    @get:Rule val folder = TemporaryFolder()

    private val index = BackupIndex(
        files = listOf(
            BackupFile("image_a.png", 200_000, "手", MediaKind.Image),
            BackupFile("pdf_b.pdf", 3, "书.pdf", MediaKind.Pdf, ContentTransform(zoom = 2f)),
        ),
        library = listOf("pdf_b.pdf", "image_a.png"),
        groups = listOf(Group("g", "人体", listOf("image_a.png"))),
        boards = listOf(Board("b", "拼图", objects = listOf(BoardObject("o", "image_a.png", 1f, 2f, 3f, 4f)))),
    )

    private fun saved(): ByteArray {
        val source = folder.newFolder()
        File(source, "image_a.png").writeBytes(ByteArray(200_000) { (it * 31).toByte() })
        File(source, "pdf_b.pdf").writeBytes(byteArrayOf(1, 2, 3))
        return ByteArrayOutputStream().also { out -> BackupArchive.write(out, index, { File(source, it) }) {} }.toByteArray()
    }

    private fun read(bytes: ByteArray, into: File = folder.newFolder()) = BackupArchive.read(bytes.inputStream(), into) {}

    private fun problemOf(bytes: ByteArray) = assertThrows(BackupException::class.java) { read(bytes) }.problem

    private fun zipOf(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> entries.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    }.toByteArray()

    @Test fun `what is saved comes back`() {
        val target = folder.newFolder()
        assertEquals(index, read(saved(), target))
        assertArrayEquals(ByteArray(200_000) { (it * 31).toByte() }, File(target, "image_a.png").readBytes())
    }

    @Test fun `a cut or incomplete backup is refused`() {
        val bytes = saved()
        assertEquals(BackupProblem.Damaged, problemOf(bytes.copyOf(bytes.size / 2)))
        assertEquals(BackupProblem.Damaged, problemOf(zipOf("pinimage.json" to JsonCodec.json.encodeToString(BackupIndex.serializer(), index).toByteArray())))
    }

    @Test fun `other files are not backups`() {
        assertEquals(BackupProblem.NotABackup, problemOf("text".toByteArray()))
        assertEquals(BackupProblem.NotABackup, problemOf(ByteArray(0)))
        assertEquals(BackupProblem.NotABackup, problemOf(zipOf("a.txt" to byteArrayOf(1))))
    }

    @Test fun `a newer format is refused`() {
        assertEquals(BackupProblem.NewerVersion, problemOf(zipOf("pinimage.json" to """{"format":9,"files":[],"library":[],"groups":[],"boards":[]}""".toByteArray())))
    }

    @Test fun `nothing is written outside the folder`() {
        val target = folder.newFolder("inner")
        val bad = """{"files":[{"name":"../evil","size":1,"title":"x","kind":"Image"}],"library":[],"groups":[],"boards":[]}"""
        val error = assertThrows(BackupException::class.java) {
            read(zipOf("pinimage.json" to bad.toByteArray(), "files/../evil" to byteArrayOf(1)), target)
        }
        assertEquals(BackupProblem.Damaged, error.problem)
        assertFalse(File(target.parentFile, "evil").exists())
    }

    @Test fun `a file larger than announced is refused`() {
        val list = """{"files":[{"name":"a.png","size":1,"title":"x","kind":"Image"}],"library":[],"groups":[],"boards":[]}"""
        assertEquals(BackupProblem.Damaged, problemOf(zipOf("pinimage.json" to list.toByteArray(), "files/a.png" to ByteArray(500))))
    }

    @Test fun `restoring adds and does not replace`() {
        assertEquals(listOf("a", "b", "c"), mergeLibrary(listOf("a", "b"), listOf("b", "c")))
        val here = listOf(Group("1", "手", listOf("a")), Group("2", "脸"))
        val merged = mergeGroups(here, listOf(Group("9", "手", listOf("b")), Group("8", "脚", listOf("a", "c"))))
        assertEquals(listOf(Group("1", "手", listOf("a", "b")), Group("2", "脸"), Group("8", "脚", listOf("c"))), merged)
    }

    @Test fun `a changed board keeps its changes and the old one comes back once`() {
        val old = Board("b", "旧")
        val new = Board("b", "新")
        val once = mergeBoards(listOf(new), listOf(old)) { "n" }
        assertEquals(listOf(new, old.copy(id = "n")), once)
        assertEquals(once, mergeBoards(once, listOf(old)) { "m" })
    }
}
