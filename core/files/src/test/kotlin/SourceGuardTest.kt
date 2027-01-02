import app.duofiles.core.files.*
import java.nio.file.Files
import java.nio.file.Paths
import net.lingala.zip4j.ZipFile
import org.junit.Assert.*
import org.junit.Test

class SourceGuardTest {
    /** Path es Iterable: "seleccion + ruta" agrega carpetas sueltas y compila sin avisar. */
    @Test fun ningunaSeleccionUsaMasOMenos() {
        val dir = listOf("../../app/src/main/kotlin", "app/src/main/kotlin").map { Paths.get(it) }.first { Files.isDirectory(it) }
        val bad = Regex("""\b(picked|selected)\s*[+-]=?\s*[A-Za-z]""")
        val found = Files.list(dir).use { files ->
            files.iterator().asSequence().flatMap { f ->
                Files.readAllLines(f).filter { bad.containsMatchIn(it) }.map { "${f.fileName}: ${it.trim()}" }.asSequence()
            }.toList()
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test fun losBuscadoresSonDelgadosYSinBotonesDeAlcance() {
        val dir = listOf("../../app/src/main/kotlin", "app/src/main/kotlin").map { Paths.get(it) }.first { Files.isDirectory(it) }
        val screen = Files.readString(dir.resolve("SearchScreen.kt"))
        assertFalse("En esta carpeta" in screen || "En todo el almacenamiento" in screen)
        assertTrue("SearchField(m.query" in screen)
        assertFalse("\"Ir\"" in screen)
        // En Recientes no hay casillas fijas: se marca manteniendo presionado.
        assertFalse("Checkbox(key in m.picked" in screen)
        assertTrue("SearchField(query" in Files.readString(dir.resolve("Editor.kt")))
    }

    @Test fun zipDeCarpetasDistintasNoPierdeArchivos() {
        val root = Files.createTempDirectory("dup")
        val a = Files.writeString(Files.createDirectories(root.resolve("a")).resolve("icono.png"), "uno")
        val b = Files.writeString(Files.createDirectories(root.resolve("b")).resolve("icono.png"), "dos")
        val zip = root.resolve("s.zip")
        compress(listOf(a, b), zip)
        val out = root.resolve("out")
        ZipFile(zip.toFile()).use { it.extractAll(out.toString()) }
        assertEquals("uno", Files.readString(out.resolve("icono.png")))
        assertEquals("dos", Files.readString(out.resolve("icono (2).png")))
    }
}
