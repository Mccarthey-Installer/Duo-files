import app.duofiles.core.files.*
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test

class SearchHitsTest {
    private fun e(p: String, dir: Boolean = false, time: Long = 0) = Entry(Paths.get(p), dir, 1, time)
    private val index = listOf(e("/s/Download", true), e("/s/Download/Every Proxy.apk", time = 1),
        e("/s/Download/Extra.apk", time = 5), e("/s/Eventos", true), e("/s/Eventos/foto.jpg"))
    private fun names(list: List<Entry>) = list.map { it.path.fileName.toString() }

    @Test fun muestraElArchivoYNoSuCarpeta() {
        val hits = searchHits(index, "e", SearchFilter.APPS)
        assertEquals(listOf("Extra.apk", "Every Proxy.apk"), names(hits.files))
        assertTrue(hits.folders.isEmpty())
    }
    @Test fun laCarpetaSaleSoloSiSuNombreCoincide() {
        val hits = searchHits(index, "ev")
        assertEquals(listOf("Eventos"), names(hits.folders))
        assertEquals(listOf("Every Proxy.apk"), names(hits.files))
    }
}
