import app.duofiles.core.files.*
import java.nio.file.*
import org.junit.Assert.*
import org.junit.Test

class DeleteTest {
    private val root = Files.createTempDirectory("del")
    private val ops = FileOps()
    private fun file(name: String): Path {
        val p = root.resolve(name); Files.createDirectories(p.parent); return Files.writeString(p, "x")
    }
    private val deny: (Path) -> Unit = {
        if (it.fileName.toString().startsWith("fijo")) throw AccessDeniedException(it.toString())
        Files.delete(it)
    }

    @Test fun miles_deArchivosYCarpetasMezclados() {
        val kinds = listOf("mp3", "mp4", "jpg", "pdf")
        val loose = (1..2000).map { file("suelto$it.${kinds[it % 4]}") }
        val folders = (1..50).map { d ->
            repeat(40) { file("c$d/sub/.oculto/f$it") }
            repeat(10) { file("c$d/ñ á 🎵 $it.txt") }
            root.resolve("c$d")
        }
        var last = 0
        val report = ops.deleteAll(loose + folders) { last = it }
        assertEquals(2050, last)
        assertTrue(report.pending.isEmpty() && report.failures.isEmpty())
        assertTrue(ops.list(root).isEmpty())
    }

    @Test fun unFalloNoDetieneElRestoYSeInformaLaRutaExacta() {
        val first = file("fijo.txt")
        val locked = file("carpeta/dentro/fijo.db")
        val sibling = file("carpeta/dentro/borrable.jpg")
        val other = file("carpeta/z/borrable.mp3")
        val last = file("ultimo.pdf")
        val report = ops.deleteAll(listOf(first, root.resolve("carpeta"), last), deny)
        assertEquals(listOf(first, root.resolve("carpeta")), report.pending)
        assertEquals(setOf(first, locked), report.failures.map { it.path }.toSet())
        assertTrue(report.failures.all { it.reason == "Android no da permiso" })
        assertFalse(Files.exists(sibling) || Files.exists(other) || Files.exists(last))
    }

    @Test fun repetidosYaBorradosNoSonError() {
        val inside = file("d/a.txt")
        val report = ops.deleteAll(listOf(root.resolve("d"), inside, root.resolve("no-existe")))
        assertTrue(report.pending.isEmpty() && report.failures.isEmpty())
    }

    @Test fun vuelveALeerLaCarpetaSiApareceAlgoNuevo() {
        file("d/a"); var added = false
        val report = ops.deleteAll(listOf(root.resolve("d")), { p ->
            if (p == root.resolve("d") && !added) { added = true; file("d/tarde"); throw DirectoryNotEmptyException("$p") }
            Files.delete(p)
        })
        assertTrue(report.pending.isEmpty())
        assertFalse(Files.exists(root.resolve("d")))
    }

    @Test fun noDaPorBorradoLoQueSigueEnElDisco() {
        val stubborn = file("a")
        val report = ops.deleteAll(listOf(stubborn), remover = {})
        assertEquals(listOf(stubborn), report.pending)
        assertEquals(1, report.failures.size)
    }

    @Test fun cancelarListaLoPendiente() {
        val items = (1..5).map { file("f$it") }
        var stop = false
        val report = FileOps(cancelled = { stop }).deleteAll(items) { if (it == 2) stop = true }
        assertTrue(report.cancelled)
        assertEquals(items.drop(2), report.pending)
        assertEquals(items.drop(2), report.failures.map { it.path })
    }

    @Test fun noSigueEnlaces() {
        val keep = file("fuera/importante")
        val dir = Files.createDirectory(root.resolve("d"))
        Files.createSymbolicLink(dir.resolve("enlace"), keep.parent)
        ops.deleteAll(listOf(dir))
        assertTrue(Files.exists(keep)); assertFalse(Files.exists(dir))
    }

    @Test fun reglasDeApertura() {
        assertTrue(listOf("a.zip", "A.ZIP", "b.jar", "c.xapk").all { isBrowsableArchive(it) })
        assertFalse(listOf("a.apk", "d.docx", "e.rar").any { isBrowsableArchive(it) })
        assertTrue(isUnsupportedArchive("e.rar"))
        assertTrue(".rar" in unopenableReason("e.rar"))
    }

    @Test fun zipDentroDeOtroZipSeExplora() {
        val inner = root.resolve("dentro.zip").also { compress(listOf(file("nota.txt")), it) }
        val outer = root.resolve("fuera.zip").also { compress(listOf(inner), it) }
        val out = Files.createDirectory(root.resolve("tmp"))
        val copy = extractItem(outer, listZip(outer).single(), out)
        assertEquals(listOf("nota.txt"), listZip(copy).map { it.path })
    }
}
