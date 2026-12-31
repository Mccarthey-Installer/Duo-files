import app.duofiles.core.files.*
import java.nio.file.*
import org.junit.Test
import org.junit.Assert.*

class FileOpsTest {
    private val root = Files.createTempDirectory("duo")
    private val ops = FileOps()
    private fun dir(n: String) = Files.createDirectories(root.resolve(n))
    private fun file(p: Path, text: String) = Files.writeString(p, text)

    @Test fun copiaCarpetaCompleta() {
        val a = dir("a/sub"); file(a.resolve("x.sh"), "echo")
        val out = ops.copy(root.resolve("a"), dir("b"), Conflict.SKIP)!!
        assertEquals("echo", Files.readString(out.resolve("sub/x.sh")))
    }
    @Test fun conflictos() {
        val src = file(dir("a").resolve("n.txt"), "nuevo"); val b = dir("b")
        val old = file(b.resolve("n.txt"), "viejo")
        assertNull(ops.copy(src, b, Conflict.SKIP))
        assertEquals("n (2).txt", ops.copy(src, b, Conflict.KEEP_BOTH)!!.fileName.toString())
        ops.copy(src, b, Conflict.REPLACE)
        assertEquals("nuevo", Files.readString(old))
    }
    @Test fun moverCopiandoYVerificando() {
        val src = file(dir("a").resolve("n.txt"), "dato")
        val out = FileOps(useRename = false).move(src, dir("b"), Conflict.SKIP)!!
        assertFalse(Files.exists(src)); assertEquals("dato", Files.readString(out))
    }
    @Test fun moverEnElMismoSitioNoBorra() {
        val src = file(dir("a").resolve("n.txt"), "dato")
        ops.move(src, src.parent, Conflict.REPLACE); assertTrue(Files.exists(src))
    }
    @Test(expected = IllegalArgumentException::class) fun noCopiaDentroDeSiMisma() {
        dir("a/sub"); ops.copy(root.resolve("a"), root.resolve("a/sub"), Conflict.SKIP)
    }
    @Test fun cancelarNoDejaRestos() {
        val src = file(dir("a").resolve("n.txt"), "dato"); val b = dir("b")
        assertThrows(Cancelled::class.java) { FileOps(cancelled = { true }).copy(src, b, Conflict.SKIP) }
        assertTrue(ops.list(b).isEmpty())
    }
    @Test fun nombresInvalidos() {
        assertThrows(IllegalArgumentException::class.java) { ops.createDir(root, "../fuera") }
    }
    @Test fun enterSoloConTodoSeleccionado() {
        val n = "echo\n".repeat(10_000).length
        assertTrue(enterClearsDocument(true, 0, n, n)); assertTrue(enterClearsDocument(true, n, 0, n))
        assertFalse(enterClearsDocument(true, 0, n - 1, n)); assertFalse(enterClearsDocument(false, 0, n, n))
        assertFalse(enterClearsDocument(true, 0, 0, 0))
    }
}
