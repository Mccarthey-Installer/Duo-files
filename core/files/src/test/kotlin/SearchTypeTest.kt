import app.duofiles.core.files.*
import org.junit.Assert.*
import org.junit.Test

class SearchTypeTest {
    @Test fun porExtensionConOSinPunto() {
        for (q in listOf(".apk", "apk", "APK")) {
            assertTrue(matchesSearch("Calculadora_1.apk", false, q))
            assertFalse(matchesSearch("Calculadora_1.zip", false, q))
        }
        assertTrue(matchesSearch("cancion.MP3", false, "mp3"))
    }
    @Test fun carpetasPorNombre() {
        assertTrue(matchesSearch("Download", true, "down"))
        assertFalse(matchesSearch("x.mp3", true, "mp3"))
    }
    @Test fun filtros() {
        assertTrue(matchesSearch("a.flac", false, "", SearchFilter.MUSIC))
        assertFalse(matchesSearch("a.flac", false, "", SearchFilter.APPS))
        assertTrue(matchesSearch("DCIM", true, "", SearchFilter.FOLDERS))
        assertFalse(matchesSearch("foto.jpg", false, "z", SearchFilter.IMAGES))
        assertFalse(matchesSearch("a.txt", false, ""))
    }
}
