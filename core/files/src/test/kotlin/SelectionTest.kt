import app.duofiles.core.files.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test

class SelectionTest {
    private val a = Paths.get("/storage/emulated/0/log/a.zip")
    private val b = Paths.get("/storage/emulated/0/log/b.zip")

    @Test fun seleccionaRutasCompletas() {
        val two = emptySet<Path>().add(a).add(b)
        assertEquals(setOf<Path>(a, b).size, two.size)
        assertTrue(a in two && b in two)
        val one = two.toggle(a)
        assertEquals(1, one.size); assertTrue(b in one)
        assertEquals(2, one.toggle(a).size)
    }
    @Test fun nombresDeZip() {
        val root = Files.createTempDirectory("n")
        val src = Files.writeString(root.resolve("a.txt"), "x")
        for (name in listOf("Copia_Alexa-v1.68.zip", "Documentos 2026.zip", "Backup#01.zip", "Configuración_Aiko_2026.zip")) {
            assertTrue(validFileName(name))
            compress(listOf(src), root.resolve(name))
            assertTrue(Files.exists(root.resolve(name)))
        }
        assertFalse(validFileName("a:b.zip")); assertFalse(validFileName("a/b")); assertFalse(validFileName("  "))
    }
}
