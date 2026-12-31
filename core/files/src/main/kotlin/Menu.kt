package app.duofiles.core.files

enum class MenuItem(val label: String) {
    OPEN("Abrir"), SHARE("Compartir"), DELETE("Eliminar"), MOVE("Mover al otro panel"),
    COPY("Copiar al otro panel"), COMPRESS("Comprimir"),
    RENAME("Renombrar"), DUPLICATE("Duplicar"), EDIT("Editar"), INFO("Información"),
    RESTORE("Restaurar original"), OPEN_WITH("Abrir con…"), EXTRACT("Extraer"), SELECT_MORE("Seleccionar varios");

    /** Las seis primeras se muestran destacadas. */
    val primary get() = ordinal <= COMPRESS.ordinal
}

data class MenuTarget(val name: String, val isDirectory: Boolean, val editable: Boolean = false)

/** Opciones que tienen sentido para la selección, siempre en el orden de MenuItem. */
fun menuFor(selection: List<MenuTarget>): List<MenuItem> {
    val one = selection.singleOrNull()
    val noFolders = selection.none { it.isDirectory }
    return MenuItem.entries.filter {
        when (it) {
            MenuItem.OPEN, MenuItem.RENAME -> one != null
            MenuItem.SHARE -> selection.isNotEmpty() && noFolders
            MenuItem.EDIT -> one != null && !one.isDirectory && one.editable
            MenuItem.RESTORE -> one != null && originalName(one.name) != null
            MenuItem.OPEN_WITH -> one != null && !one.isDirectory
            MenuItem.EXTRACT -> noFolders && selection.isNotEmpty() && selection.all { t -> t.name.endsWith(".zip", true) }
            else -> selection.isNotEmpty()
        }
    }
}

/** Tipo común para compartir: el mismo, la familia ("image/…") o cualquiera. */
fun commonMime(types: List<String>): String {
    types.distinct().singleOrNull()?.let { return it }
    val family = types.map { it.substringBefore('/') }.distinct().singleOrNull()
    return if (family == null || family == "*") "*/*" else "$family/*"
}
