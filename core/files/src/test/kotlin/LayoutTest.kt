import app.duofiles.core.files.*
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test

class LayoutTest {
    private fun e(p: String, time: Long) = Entry(Paths.get(p), false, 1, time)

    @Test fun agrupaPorCarpeta() {
        val groups = groupByFolder(listOf(e("/s/WhatsApp/a.jpg", 1), e("/s/Facebook/b.jpg", 5), e("/s/WhatsApp/c.jpg", 9)))
        assertEquals(listOf("WhatsApp", "Facebook"), groups.map { it.dir.fileName.toString() })
        assertEquals(listOf("c.jpg", "a.jpg"), groups[0].files.map { it.path.fileName.toString() })
    }

    @Test fun ampliacionParaCubrir() {
        assertEquals(1f, fillScale(1080, 2340, 1080, 2340), 0.001f)
        assertEquals(2.1667f, fillScale(1000, 1000, 1080, 2340), 0.001f)
        assertEquals(1f, fillScale(0, 0, 1080, 2340), 0f)
    }

    @Test fun creaArchivoSinPisar() {
        val root = Files.createTempDirectory("c")
        val file = FileOps().createFile(root, "nuevo.sh")
        assertEquals(0L, Files.size(file))
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { FileOps().createFile(root, "nuevo.sh") }
        assertThrows(IllegalArgumentException::class.java) { FileOps().createFile(root, "../x") }
    }
}
