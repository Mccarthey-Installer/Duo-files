import app.duofiles.core.files.*
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import org.junit.Assert.*
import org.junit.Test

class DownloadsTest {
    @Test fun historialDistingueDescargasDeOperacionesPropias() {
        val root = Files.createTempDirectory("dl")
        val folder = Files.createDirectory(root.resolve("Download"))
        val store = root.resolve("log.tsv")
        val log = DownloadLog(store, listOf(folder))
        val first = Files.writeString(folder.resolve("a.pdf"), "uno")
        Files.writeString(folder.resolve("b.crdownload"), "x")
        val before = log.scan { 5L }
        val copy = Files.copy(first, folder.resolve("copia.pdf"))
        log.internal(before)
        log.scan { 9L }
        assertEquals(listOf(first), log.downloads().map { it.path })
        val moved = Files.move(first, root.resolve("a.pdf"))
        log.relocate(first, moved)
        assertEquals(listOf(moved), DownloadLog(store, listOf(folder)).downloads().map { it.path })
        Files.delete(moved); Files.delete(copy); log.scan { null }
        assertTrue(log.downloads().isEmpty())
        assertEquals(listOf(moved), log.gone().map { it.path })
    }

    @Test fun horaDeLlegadaNoSeTomaDeLaFechaInterna() {
        val root = Files.createTempDirectory("hora")
        val folder = Files.createDirectory(root.resolve("Download"))
        val store = root.resolve("log.tsv")
        val now = 100_000_000L
        val apk = Files.writeString(folder.resolve("app.apk"), "uno")
        // Como un APK extraído de un ZIP de GitHub: fecha interna 6 horas adelantada.
        Files.setLastModifiedTime(apk, FileTime.fromMillis(now + 21_600_000))
        val log = DownloadLog(store, listOf(folder))
        log.scan({ null }, { now - 1000 }, { now })
        assertEquals(now - 1000, log.downloads().single().added)
        // Historial de la versión anterior, con la hora falsa ya guardada.
        val old = Files.readAllLines(store).single().split('\t')
        Files.write(store, listOf("D\t${now + 21_600_000}\t${old[2]}\t${old[3]}"))
        val repaired = DownloadLog(store, listOf(folder))
        repaired.scan({ now - 2000 }, { now - 1000 }, { now })
        assertEquals(now - 2000, repaired.downloads().single().added)
        // Si lo reemplazan, cuenta como llegada nueva.
        Files.writeString(apk, "otra version")
        repaired.scan({ now - 2000 }, { now + 5000 }, { now + 6000 })
        assertEquals(now + 5000, repaired.downloads().single().added)
    }
}
