import app.duofiles.core.files.*
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class TransferTest {
    private val root = Files.createTempDirectory("t")
    private val a = Files.createDirectories(root.resolve("a"))
    private val b = Files.createDirectories(root.resolve("b"))
    private val file = Files.writeString(a.resolve("foto.jpg"), "1")
    private val folder = Files.createDirectories(a.resolve("Mis Cosas")).also { Files.writeString(it.resolve("x"), "x") }
    private val names = mutableListOf<String>()
    private fun run(move: Boolean, conflict: Conflict = Conflict.KEEP_BOTH, ops: FileOps = FileOps(), vararg src: java.nio.file.Path) =
        ops.transfer(src.toList(), b, move, conflict) { names.add(it) }

    @Test fun copiaArchivosYCarpetas() {
        run(false, src = arrayOf(file, folder))
        assertEquals(listOf("foto.jpg", "Mis Cosas"), names)
    }
    @Test fun moverAvisaElNombreFinal() {
        Files.writeString(b.resolve("foto.jpg"), "otro")
        run(true, src = arrayOf(file))
        assertEquals(listOf("foto (2).jpg"), names)
    }
    @Test fun omitidoOEnElMismoSitioNoSeMarca() {
        Files.writeString(b.resolve("foto.jpg"), "otro")
        run(false, Conflict.SKIP, src = arrayOf(file))
        FileOps().transfer(listOf(file), a, true, Conflict.REPLACE) { names.add(it) }
        assertTrue(names.isEmpty())
    }
    @Test fun siFallaSoloQuedaLoQueLlego() {
        assertThrows(Exception::class.java) { run(false, src = arrayOf(file, a.resolve("no-existe"), folder)) }
        assertEquals(listOf("foto.jpg"), names)
    }
    @Test fun canceladoNoSeMarca() {
        assertThrows(Cancelled::class.java) { run(false, ops = FileOps(cancelled = { true }), src = arrayOf(file)) }
        assertTrue(names.isEmpty())
    }
}
