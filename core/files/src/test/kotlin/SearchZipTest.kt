import app.duofiles.core.files.*
import java.nio.file.Files
import net.lingala.zip4j.ZipFile
import org.junit.Assert.*
import org.junit.Test

class SearchZipTest {
    @Test fun buscaSoloPorPrefijo() {
        val names = listOf("Facebook", "Fotos", "Facturas", "Mi_Facebook", "Documento_Facebook")
        assertEquals(listOf("Facebook", "Fotos", "Facturas"), names.filter { matchesPrefix(it, "f") })
        assertEquals(listOf("Facebook", "Facturas"), names.filter { matchesPrefix(it, "FAC") })
        assertFalse(matchesPrefix("x", ""))
    }
    @Test fun indexaSubcarpetas() {
        val root = Files.createTempDirectory("s")
        Files.writeString(Files.createDirectories(root.resolve("a/b")).resolve("Mi archivo #1.sh"), "x")
        val found = mutableListOf<String>()
        indexTree(root, { false }) { list -> found += list.map { it.path.fileName.toString() } }
        assertEquals(setOf("a", "b", "Mi archivo #1.sh"), found.toSet())
    }
    @Test fun zipConClave() {
        val root = Files.createTempDirectory("z")
        val src = Files.createDirectories(root.resolve("src/vacia")).parent
        Files.writeString(src.resolve("n.txt"), "secreto ".repeat(1000))
        val out = root.resolve("o.zip")
        compress(listOf(src), out, "1234")
        val good = root.resolve("ok")
        ZipFile(out.toFile(), "1234".toCharArray()).use { it.extractAll(good.toString()) }
        assertEquals("secreto ".repeat(1000), Files.readString(good.resolve("src/n.txt")))
        assertTrue(Files.isDirectory(good.resolve("src/vacia")))
        assertThrows(Exception::class.java) {
            ZipFile(out.toFile(), "9999".toCharArray()).use { it.extractAll(root.resolve("mal").toString()) }
        }
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { compress(listOf(src), out) }
    }
    @Test fun zipRechazosYCancelacion() {
        val root = Files.createTempDirectory("z")
        val src = Files.createDirectories(root.resolve("src"))
        assertThrows(IllegalArgumentException::class.java) { compress(listOf(src), src.resolve("o.zip")) }
        assertThrows(IllegalArgumentException::class.java) { compress(listOf(src), root.resolve("o.zip"), "1") }
        assertThrows(Cancelled::class.java) { compress(listOf(src), root.resolve("o.zip"), cancelled = { true }) }
        assertEquals(1L, Files.list(root).use { it.count() })
    }
}
