import app.duofiles.core.files.*
import org.junit.Assert.*
import org.junit.Test

class MenuShareTest {
    @Test fun ordenDeUnArchivoEditable() {
        assertEquals(listOf("Abrir", "Compartir", "Eliminar", "Mover al otro panel", "Copiar al otro panel", "Comprimir",
            "Renombrar", "Duplicar", "Editar", "Información", "Abrir con…", "Seleccionar varios"),
            menuFor(listOf(MenuTarget("a.sh", false, true))).map { it.label })
        assertEquals(6, menuFor(listOf(MenuTarget("a.sh", false, true))).count { it.primary })
    }
    @Test fun carpetaVariosYRespaldo() {
        val folder = menuFor(listOf(MenuTarget("d", true)))
        assertFalse(MenuItem.SHARE in folder || MenuItem.EDIT in folder || MenuItem.OPEN_WITH in folder)
        val many = menuFor(listOf(MenuTarget("a.jpg", false), MenuTarget("b.jpg", false)))
        assertEquals(MenuItem.SHARE, many.first())
        assertFalse(MenuItem.RENAME in many || MenuItem.EXTRACT in many)
        assertTrue(MenuItem.RESTORE in menuFor(listOf(MenuTarget("c.json.bak", false))))
        assertFalse(MenuItem.RESTORE in menuFor(listOf(MenuTarget("c.json", false))))
    }
    @Test fun tipoParaEnviarVarios() {
        assertEquals("image/jpeg", commonMime(List(25) { "image/jpeg" }))
        assertEquals("image/*", commonMime(listOf("image/jpeg", "image/png")))
        assertEquals("*/*", commonMime(listOf("image/png", "application/pdf")))
        assertEquals("*/*", commonMime(listOf("*/*", "*/x")))
    }
}
