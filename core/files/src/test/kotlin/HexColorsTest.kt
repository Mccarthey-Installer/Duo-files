import app.duofiles.core.files.*
import org.junit.Assert.*
import org.junit.Test

class HexColorsTest {
    private fun found(s: String) = hexColors(s).map { s.substring(it.start, it.end) }

    @Test fun reconoceLosCuatroFormatos() {
        assertEquals(listOf("#f4f6fb", "#fff", "#1a2a6c14", "#000a"), found("--a:#f4f6fb;b:#fff;c:#1a2a6c14;d:#000a}"))
        assertEquals(0xFF0284C7.toInt(), hexColors("#0284c7")[0].argb)
        assertEquals(0x14_1A2A6C, hexColors("#1a2a6c14")[0].argb)
        assertEquals(0xFFAABBCC.toInt(), hexColors("#abc")[0].argb)
    }
    @Test fun ignoraLoQueNoEsColor() {
        assertTrue(found("#added #12345 href=\"#fab-menu\" #1234567 # abc").isEmpty())
    }
    @Test fun transparenciaYContraste() {
        assertEquals(-1, flatten(0, -1))
        assertEquals(-1, textOn(0xFF151A2E.toInt()))
        assertEquals(0xFF000000.toInt(), textOn(0xFFF4F6FB.toInt()))
    }
}
