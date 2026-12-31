package app.duofiles.core.files

import java.nio.file.Path

// Path es Iterable<Path>: con + y - se agregarían sus carpetas sueltas. Usar siempre *Element.
fun Set<Path>.add(path: Path): Set<Path> = plusElement(path)
fun Set<Path>.toggle(path: Path): Set<Path> = if (path in this) minusElement(path) else plusElement(path)

private const val FORBIDDEN = "\\/:*?\"<>|"

/** Nombre aceptado por el almacenamiento compartido de Android. */
fun validFileName(name: String) =
    name.isNotBlank() && name != "." && name != ".." && name.none { it in FORBIDDEN || it < ' ' }
