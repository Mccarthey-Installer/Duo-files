import app.duofiles.core.files.*
import java.nio.file.Files
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class DetailsTest {
    @Test fun pesoYFecha() {
        assertEquals("0B", formatSize(0)); assertEquals("1.00K", formatSize(1024))
        assertEquals("214.62K", formatSize(219771)); assertEquals("6.57M", formatSize(6889144))
        assertEquals("2.00G", formatSize(2L shl 30))
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals("70-01-01\u00a000:00  0B", detailLine(0, 0, utc))
        assertEquals("70-01-01\u00a000:00  …", detailLine(0, null, utc))
    }
    @Test fun pesoDeCarpeta() {
        val root = Files.createTempDirectory("f")
        Files.write(Files.createDirectories(root.resolve("a/b")).resolve("x"), ByteArray(100))
        Files.write(root.resolve("y"), ByteArray(23))
        assertEquals(123L, folderSize(root))
        assertEquals(0L, folderSize(Files.createDirectory(root.resolve("vacia"))))
        assertThrows(Cancelled::class.java) { folderSize(root) { true } }
    }
}
