package app.duofiles.core.files

enum class ViewMode(val label: String) { LIST("Lista"), GRID("Cuadrícula"), DETAIL("Detalles") }

data class ViewSetting(val mode: ViewMode = ViewMode.GRID, val large: Boolean = true)

/** Cada categoría del buscador guarda su vista; sin categoría es "ALL". */
fun viewKey(filter: SearchFilter?): String = filter?.name ?: "ALL"

/**
 * Vista guardada de una categoría. Si todavía no se configuró, usa la vista general
 * de versiones anteriores ("view" y "viewLarge") para no perder lo que ya estaba elegido.
 */
fun savedView(key: String, stored: (String) -> Any?): ViewSetting {
    val name = stored("view_$key") ?: stored("view")
    val large = stored("viewLarge_$key") ?: stored("viewLarge")
    return ViewSetting(ViewMode.entries.firstOrNull { it.name == name } ?: ViewMode.GRID, large as? Boolean ?: true)
}
