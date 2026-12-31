import app.duofiles.core.files.*
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class ExtractTest {
    private val root = Files.createTempDirectory("x")

    @Test fun extraeConClaveSinPisar() {
        val src = Files.createDirectories(root.resolve("datos/sub")).parent
        Files.writeString(src.resolve("sub/a.txt"), "hola")
        val zip = root.resolve("datos.zip")
        compress(listOf(src), zip, "4321")
        assertThrows(Exception::class.java) { extract(zip, root, "1111") }
        assertThrows(IllegalArgumentException::class.java) { extract(zip, root) }
        val out = extract(zip, root, "4321")
        assertEquals("datos (2)", out.fileName.toString())
        assertEquals("hola", Files.readString(out.resolve("datos/sub/a.txt")))
        assertEquals(3L, Files.list(root).use { it.count() })
    }
    @Test fun rechazaRutasPeligrosas() {
        val zip = root.resolve("mal.zip")
        ZipOutputStream(Files.newOutputStream(zip)).use { it.putNextEntry(ZipEntry("../fuera.txt")); it.write(1); it.closeEntry() }
        assertThrows(Exception::class.java) { extract(zip, root) }
        assertEquals(1L, Files.list(root).use { it.count() })
    }
    @Test fun extensionYTexto() {
        assertTrue(matchesQuery("juego.APK", ".apk")); assertFalse(matchesQuery("apk.txt", ".apk"))
        assertTrue(looksLikeText(Files.writeString(root.resolve("a.bin"), "8.8.8.8")))
        assertFalse(looksLikeText(Files.write(root.resolve("b.bin"), byteArrayOf(1, 0, 2))))
    }
}
