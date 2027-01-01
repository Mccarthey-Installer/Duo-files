import app.duofiles.core.files.matchLabel
import org.junit.Assert.*
import org.junit.Test

class MatchLabelTest {
    @Test fun contadorDelBuscadorDelEditor() {
        assertEquals("Sin resultados", matchLabel(-1, 0))
        assertEquals("1/12", matchLabel(0, 12))
        assertEquals("12/12", matchLabel(11, 12))
        assertEquals("12", matchLabel(-1, 12))
    }
}
