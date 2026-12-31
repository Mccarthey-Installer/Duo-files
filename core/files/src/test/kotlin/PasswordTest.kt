import app.duofiles.core.files.*
import java.nio.file.Files
import net.lingala.zip4j.ZipFile
import org.junit.Assert.*
import org.junit.Test

class PasswordTest {
    private val root = Files.createTempDirectory("p")
    private val src = Files.writeString(root.resolve("a.txt"), "hola")

    @Test fun seConservaCadaCaracter() {
        val keys = listOf("x", " con espacios ", "Alexa#2026 ñ", "!@#\$%^&*()_+-={}[]|\\:;\"'<>,.?/~`", "Ab1".repeat(40))
        keys.forEachIndexed { i, key ->
            val zip = root.resolve("$i.zip")
            compress(listOf(src), zip, key)
            val out = extract(zip, Files.createDirectory(root.resolve("o$i")), key)
            assertEquals("hola", Files.readString(out.resolve("a.txt")))
            // Un carácter distinto o de menos no abre.
            assertThrows(Exception::class.java) { extract(zip, root, key + "z") }
            if (key != key.trim()) assertThrows(Exception::class.java) { extract(zip, root, key.trim()) }
        }
    }

    @Test fun confirmacion() {
        assertNotNull(passwordError("", ""))
        assertNotNull(passwordError("abc", ""))
        assertEquals("Las contraseñas no coinciden", passwordError("abc", "abC"))
        assertNotNull(passwordError("abc", "abc "))
        assertNull(passwordError("abc ", "abc "))
    }

    @Test fun todoArchivoQuedaCifradoAunqueEsteVacio() {
        Files.createFile(root.resolve("vacio"))
        val zip = root.resolve("v.zip")
        compress(listOf(src, root.resolve("vacio")), zip, "k1")
        ZipFile(zip.toFile()).use { f -> assertTrue(f.fileHeaders.all { it.isEncrypted }) }
    }

    @Test fun carpetaSinArchivosNoAdmiteClave() {
        val empty = Files.createDirectory(root.resolve("vacia"))
        assertThrows(IllegalArgumentException::class.java) { compress(listOf(empty), root.resolve("e.zip"), "k1") }
        assertFalse(Files.exists(root.resolve("e.zip")))
    }
}
