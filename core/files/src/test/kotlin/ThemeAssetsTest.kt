import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test

class ThemeAssetsTest {
    /** Sora lee "settings" (lista) o, si no está, "colors". Sin ninguna de las dos se cierra la app. */
    @Test fun todosLosTemasLosPuedeLeerElEditor() {
        val dir = listOf("../../app/src/main/assets/textmate", "app/src/main/assets/textmate")
            .map { Paths.get(it) }.first { Files.isDirectory(it) }
        val themes = Files.list(dir).use { s -> s.iterator().asSequence()
            .filter { it.toString().endsWith(".json") && it.fileName.toString() != "languages.json" }.toList() }
        assertTrue(themes.size >= 2)
        val bad = themes.filterNot {
            val text = Files.readString(it)
            Regex("\"settings\"\\s*:\\s*\\[").containsMatchIn(text) || Regex("\"colors\"\\s*:\\s*\\{").containsMatchIn(text)
        }.map { it.fileName.toString() }
        assertEquals(emptyList<String>(), bad)
    }
}
