import app.duofiles.core.files.*
import java.nio.file.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class ZipBrowseTest {
    private val root = Files.createTempDirectory("zb")
    private fun sample(password: String): Path {
        val src = Files.createDirectories(root.resolve("src/sub")).parent
        Files.writeString(src.resolve("sub/a.txt"), "hola")
        Files.writeString(src.resolve("b.txt"), "adios!")
        return root.resolve("z${password.length}.zip").also { compress(listOf(src), it, password) }
    }

    @Test fun detectaSiTieneClave() {
        assertFalse(zipEncrypted(sample("")))
        val locked = sample("secreta")
        assertTrue(zipEncrypted(locked))
        assertTrue(zipPasswordWorks(locked, "secreta"))
        assertFalse(zipPasswordWorks(locked, "Secreta"))
        assertFalse(zipPasswordWorks(locked, ""))
    }

    @Test fun navegaPorCarpetas() {
        val items = listZip(sample(""))
        assertEquals(listOf("src"), zipChildren(items, "").map { it.name })
        assertEquals(10L, zipChildren(items, "").first().size)
        assertEquals(listOf("sub", "b.txt"), zipChildren(items, "src").map { it.name })
    }

    @Test fun carpetasNoDeclaradas() {
        val zip = root.resolve("p.zip")
        ZipOutputStream(Files.newOutputStream(zip)).use { it.putNextEntry(ZipEntry("x/y/z.txt")); it.write(1); it.closeEntry() }
        assertEquals(listOf("x", "x/y", "x/y/z.txt"), listZip(zip).map { it.path })
    }

    @Test fun extraeUnElementoSinPisar() {
        val zip = sample("k1")
        val items = listZip(zip)
        val out = Files.createDirectory(root.resolve("out"))
        val file = items.first { it.name == "a.txt" }
        assertEquals("hola", Files.readString(extractItem(zip, file, out, "k1")))
        assertEquals("a (2).txt", extractItem(zip, file, out, "k1").fileName.toString())
        val dir = extractItem(zip, items.first { it.path == "src" }, out, "k1")
        assertEquals("hola", Files.readString(dir.resolve("sub/a.txt")))
        assertThrows(java.io.IOException::class.java) { extractItem(zip, file, out, "mal") }
        assertEquals(setOf("a.txt", "a (2).txt", "src"), FileOps().list(out).map { it.path.fileName.toString() }.toSet())
    }
}
