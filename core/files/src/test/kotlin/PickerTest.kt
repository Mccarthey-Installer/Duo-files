import app.duofiles.core.files.*
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class PickerTest {
    @Test fun respetaElTipoPedido() {
        assertTrue(mimeAccepted("image/png", listOf("*/*")))
        assertTrue(mimeAccepted("image/png", listOf("image/*")))
        assertTrue(mimeAccepted("application/pdf", listOf("image/*", "application/pdf")))
        assertFalse(mimeAccepted("video/mp4", listOf("image/*", "application/pdf")))
    }

    @Test fun elSelectorVeLoNuevoSinEscribirElHistorial() {
        val root = Files.createTempDirectory("sel")
        val downloads = Files.createDirectories(root.resolve("Download"))
        val store = root.resolve("downloads.tsv")
        Files.writeString(downloads.resolve("uno.txt"), "1")
        DownloadLog(store, listOf(downloads)).scan({ null }, { null })
        val before = Files.readAllLines(store)
        Files.writeString(downloads.resolve("dos.txt"), "2")
        val picker = DownloadLog(store, listOf(downloads), true)
        picker.scan({ null }, { null })
        assertEquals(setOf("uno.txt", "dos.txt"), picker.downloads().map { it.path.fileName.toString() }.toSet())
        assertEquals(before, Files.readAllLines(store))
    }
}
