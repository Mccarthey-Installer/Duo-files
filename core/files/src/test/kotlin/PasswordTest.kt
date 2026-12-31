import app.duofiles.core.files.*
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class PasswordTest {
    @Test fun claveConLetrasYSimbolos() {
        val root = Files.createTempDirectory("p")
        val src = Files.writeString(root.resolve("a.txt"), "hola")
        val zip = root.resolve("a.zip")
        compress(listOf(src), zip, "Alexa#2026 ñ")
        assertEquals("hola", Files.readString(extract(zip, root, "Alexa#2026 ñ").resolve("a.txt")))
        assertFalse(validZipPassword("a")); assertFalse(validZipPassword("a".repeat(33))); assertTrue(validZipPassword(""))
    }
}
