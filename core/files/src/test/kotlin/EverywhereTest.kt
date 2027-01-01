import app.duofiles.core.files.*
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test

class EverywhereTest {
    private fun e(p: String, dir: Boolean = false) = Entry(Paths.get(p), dir, 1, 0)
    private val index = listOf(e("/s/DCIM/foto.jpg"), e("/s/Music/fiesta.mp3"), e("/s/Download/factura.pdf"), e("/s/Fondos", true))

    @Test fun escribirBuscaEnTodoAunqueHayaUnaCategoria() {
        for (chip in SearchFilter.entries) {
            val hits = searchHits(index, "f", activeFilter("f", chip))
            assertEquals(chip.label, 3, hits.files.size)
            assertEquals(chip.label, 1, hits.folders.size)
        }
    }
    @Test fun sinTextoLaCategoriaSigueIgual() {
        val hits = searchHits(index, "", activeFilter("", SearchFilter.IMAGES))
        assertEquals(listOf("foto.jpg"), hits.files.map { it.path.fileName.toString() })
        assertNull(activeFilter("", null))
    }
    @Test fun iconoDeDocumentoParaHtmlYSh() {
        for (name in listOf("menu.html", "Menu.HTML", "pagina.htm", "install.sh")) assertTrue(name, usesDocIcon(name))
        for (name in listOf("foto.jpg", "sh", "html", "notas.txt", "install.sh.bak")) assertFalse(name, usesDocIcon(name))
    }
}
