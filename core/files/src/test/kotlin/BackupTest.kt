import app.duofiles.core.files.*
import java.nio.file.*
import org.junit.Assert.*
import org.junit.Test

class BackupTest {
    private val root = Files.createTempDirectory("b")
    private fun file(name: String, text: String) = Files.writeString(root.resolve(name), text)
    private fun read(name: String) = Files.readString(root.resolve(name))
    private fun names(dir: Path = root) = FileOps().list(dir).map { it.path.fileName.toString() }.toSet()

    @Test fun nombres() {
        assertEquals("Configuracion.json", originalName("Configuracion.json.bak"))
        assertEquals("Configuracion.json", originalName("Configuracion.json~12.bak"))
        assertEquals("foto", originalName("foto.BAK"))
        assertNull(originalName(".bak")); assertNull(originalName("a.txt")); assertNull(originalName("...bak"))
    }

    @Test fun guardarRespaldaYNoPisaRespaldos() {
        val f = file("c.json", "v1")
        saveWithBackup(f, "v2".toByteArray())
        saveWithBackup(f, "v3".toByteArray())
        assertEquals("v3", read("c.json"))
        assertEquals("v1", read("c.json.bak"))
        assertEquals("v2", read("c.json~2.bak"))
        assertEquals(setOf("c.json", "c.json.bak", "c.json~2.bak"), names())
    }

    @Test fun sinCambiosNoCreaRespaldo() {
        val f = file("c.json", "v1")
        assertNull(saveWithBackup(f, "v1".toByteArray()))
        assertEquals(setOf("c.json"), names())
    }

    @Test fun respaldoBinarioCompleto() {
        val data = ByteArray(300_000) { (it % 251).toByte() }
        val f = Files.write(root.resolve("v.mp4"), data)
        assertArrayEquals(data, Files.readAllBytes(createBackup(f)))
    }

    @Test fun siElRespaldoFallaNoSeSobrescribe() {
        val name = "n".repeat(253) // con ".bak" supera el máximo de 255
        val f = file(name, "original")
        assertThrows(java.io.IOException::class.java) { saveWithBackup(f, "nuevo".toByteArray()) }
        assertEquals("original", read(name))
        assertEquals(setOf(name), names())
    }

    @Test fun restaurarSinOriginalConservaElBak() {
        val bak = file("c.json.bak", "antes")
        restoreBackup(bak)
        assertEquals("antes", read("c.json")); assertEquals("antes", read("c.json.bak"))
    }

    @Test fun restaurarPideConfirmacionYRespaldaLoActual() {
        val f = file("c.json", "v1")
        val bak = saveWithBackup(f, "v2".toByteArray())!!
        assertThrows(FileAlreadyExistsException::class.java) { restoreBackup(bak) }
        assertEquals("v2", read("c.json"))
        restoreBackup(bak, replace = true)
        assertEquals("v1", read("c.json")); assertEquals("v1", read("c.json.bak"))
        assertEquals("v2", read("c.json~2.bak"))
        assertEquals(setOf("c.json", "c.json.bak", "c.json~2.bak"), names())
    }

    @Test fun restaurarCanceladoNoCambiaNada() {
        file("c.json", "actual"); val bak = file("c.json.bak", "antes")
        assertThrows(Cancelled::class.java) { restoreBackup(bak, true) { true } }
        assertEquals("actual", read("c.json"))
        assertEquals(setOf("c.json", "c.json.bak"), names())
    }

    @Test fun reemplazarAlCopiarOMoverGuardaElAnterior() {
        val a = Files.createDirectory(root.resolve("a")); val b = Files.createDirectory(root.resolve("b"))
        Files.writeString(a.resolve("n.txt"), "nuevo"); Files.writeString(b.resolve("n.txt"), "viejo")
        FileOps().copy(a.resolve("n.txt"), b, Conflict.REPLACE)
        assertEquals("viejo", Files.readString(b.resolve("n.txt.bak")))
        Files.writeString(a.resolve("n.txt"), "otro")
        FileOps().move(a.resolve("n.txt"), b, Conflict.REPLACE)
        assertEquals("otro", Files.readString(b.resolve("n.txt")))
        assertEquals("nuevo", Files.readString(b.resolve("n.txt~2.bak")))
    }

    @Test fun reemplazarCarpetaLaConservaYSePuedeRestaurar() {
        val a = Files.createDirectories(root.resolve("a/d")); val b = Files.createDirectory(root.resolve("b"))
        Files.writeString(a.resolve("nuevo"), "n")
        Files.writeString(Files.createDirectory(b.resolve("d")).resolve("viejo"), "v")
        FileOps().copy(a, b, Conflict.REPLACE)
        assertEquals("v", Files.readString(b.resolve("d.bak/viejo")))
        restoreBackup(b.resolve("d.bak"), replace = true)
        assertEquals("v", Files.readString(b.resolve("d/viejo")))
        assertEquals("n", Files.readString(b.resolve("d~2.bak/nuevo")))
    }

    @Test fun conservarAmbosUnBakSigueSiendoRestaurable() {
        val a = Files.createDirectory(root.resolve("a")); val b = Files.createDirectory(root.resolve("b"))
        Files.writeString(a.resolve("x.sh.bak"), "1"); Files.writeString(b.resolve("x.sh.bak"), "2")
        val out = FileOps().copy(a.resolve("x.sh.bak"), b, Conflict.KEEP_BOTH)!!
        assertEquals("x.sh~2.bak", out.fileName.toString())
        assertEquals("2", Files.readString(b.resolve("x.sh.bak")))
    }

    @Test fun reemplazarZipGuardaElAnterior() {
        val src = file("a.txt", "hola"); val zip = file("a.zip", "zip anterior")
        compress(listOf(src), zip, overwrite = true)
        assertEquals("zip anterior", read("a.zip.bak"))
    }
}
