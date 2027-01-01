import app.duofiles.core.files.*
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class DownloadsTest {
    @Test fun historialDistingueDescargasDeOperacionesPropias() {
        val root = Files.createTempDirectory("dl")
        val folder = Files.createDirectory(root.resolve("Download"))
        val store = root.resolve("log.tsv")
        val log = DownloadLog(store, listOf(folder))
        val first = Files.writeString(folder.resolve("a.pdf"), "uno")
        Files.writeString(folder.resolve("b.crdownload"), "x")
        val before = log.scan { 5L }
        val copy = Files.copy(first, folder.resolve("copia.pdf"))
        log.internal(before)
        log.scan { 9L }
        assertEquals(listOf(first), log.downloads().map { it.path })
        val moved = Files.move(first, root.resolve("a.pdf"))
        log.relocate(first, moved)
        assertEquals(listOf(moved), DownloadLog(store, listOf(folder)).downloads().map { it.path })
        Files.delete(moved); Files.delete(copy); log.scan { null }
        assertTrue(log.downloads().isEmpty())
        assertEquals(listOf(moved), log.gone().map { it.path })
    }
}
