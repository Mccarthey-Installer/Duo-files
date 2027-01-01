import app.duofiles.core.files.*
import org.junit.Assert.*
import org.junit.Test

class ViewsTest {
    private val stored = HashMap<String, Any>()
    private fun view(f: SearchFilter?) = savedView(viewKey(f)) { stored[it] }

    @Test fun sinNadaGuardadoEsCuadriculaGrande() {
        assertEquals(ViewSetting(ViewMode.GRID, true), view(SearchFilter.MUSIC))
    }

    @Test fun cadaCategoriaGuardaLaSuya() {
        stored["view_MUSIC"] = "LIST"; stored["viewLarge_MUSIC"] = false
        stored["view_IMAGES"] = "GRID"; stored["viewLarge_IMAGES"] = true
        assertEquals(ViewSetting(ViewMode.LIST, false), view(SearchFilter.MUSIC))
        assertEquals(ViewSetting(ViewMode.GRID, true), view(SearchFilter.IMAGES))
        assertEquals(ViewSetting(ViewMode.GRID, true), view(SearchFilter.APPS))
        assertEquals(ViewSetting(ViewMode.GRID, true), view(null))
    }

    @Test fun conservaLaVistaGeneralAnteriorHastaReconfigurar() {
        stored["view"] = "DETAIL"; stored["viewLarge"] = false
        assertEquals(ViewSetting(ViewMode.DETAIL, false), view(SearchFilter.APPS))
        stored["view_APPS"] = "LIST"; stored["viewLarge_APPS"] = true
        assertEquals(ViewSetting(ViewMode.LIST, true), view(SearchFilter.APPS))
        assertEquals(ViewSetting(ViewMode.DETAIL, false), view(SearchFilter.VIDEOS))
    }

    @Test fun clavesDistintasParaCadaCategoria() {
        val keys = (SearchFilter.entries + null).map { viewKey(it) }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun valorDesconocidoNoRompe() {
        stored["view_ALL"] = "OTRA"; stored["viewLarge_ALL"] = "texto"
        assertEquals(ViewSetting(ViewMode.GRID, true), view(null))
    }
}
