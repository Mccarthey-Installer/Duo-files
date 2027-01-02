package app.duofiles.core.files

import java.io.IOException
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes

data class DeleteFailure(val path: Path, val reason: String)

/**
 * Resultado comprobado en disco. [pending] son los elementos seleccionados que siguen ahí;
 * [failures], las rutas exactas que lo impidieron; [removed], todo lo que sí se borró.
 */
class DeleteReport(
    val total: Int,
    val pending: List<Path>,
    val failures: List<DeleteFailure>,
    val removed: List<Path>,
    val cancelled: Boolean,
)

/** Veces que se vuelve a leer una carpeta si no quedó vacía. */
private const val PASSES = 3

/** Solo es true si el sistema confirma que no está: sin permiso para mirar no cuenta como borrado. */
private fun gone(p: Path) = Files.notExists(p, LinkOption.NOFOLLOW_LINKS)

private fun reason(path: Path, e: Exception): String {
    val text = path.toString()
    return when {
        "/Android/data" in text || "/Android/obb" in text -> "carpeta protegida por Android"
        e is AccessDeniedException -> "Android no da permiso"
        e is DirectoryNotEmptyException -> "la carpeta no quedó vacía: otra aplicación puede estar escribiendo en ella"
        e is FileSystemException -> e.reason ?: "el sistema rechazó la operación (${e.javaClass.simpleName})"
        else -> e.message ?: e.javaClass.simpleName
    }
}

/**
 * Elimina todos los [items] con su contenido. Un fallo no detiene el resto.
 * No sigue enlaces: de un enlace se borra solo el enlace. Bloqueante.
 */
fun FileOps.deleteAll(
    items: List<Path>,
    remover: (Path) -> Unit = { Files.delete(it) },
    progress: (Int) -> Unit = {},
): DeleteReport {
    val failures = LinkedHashMap<Path, String>()
    val removed = ArrayList<Path>()

    fun unlink(p: Path): Boolean = try {
        remover(p); removed.add(p); advance(1); true
    } catch (e: NoSuchFileException) { true }

    /** true si [p] ya no está. */
    fun remove(p: Path): Boolean {
        check()
        try {
            if (!Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).isDirectory)
                return unlink(p)
            var pass = 1
            while (true) {
                var listing: Exception? = null
                // Primero se lee la lista completa: borrar mientras se recorre puede saltarse entradas.
                val children = try {
                    Files.newDirectoryStream(p).use { it.toList() }
                } catch (e: NoSuchFileException) { return true }
                catch (e: IOException) { listing = e; emptyList() }
                catch (e: DirectoryIteratorException) { listing = e; emptyList() }
                var complete = true
                // Se intenta con todos, aunque alguno falle.
                for (child in children) if (!remove(child)) complete = false
                if (!complete) return false
                try {
                    return unlink(p)
                } catch (e: DirectoryNotEmptyException) {
                    if (listing != null) throw listing
                    if (pass++ >= PASSES) throw e
                } catch (e: IOException) { throw listing ?: e }
            }
        } catch (e: Cancelled) { throw e }
        catch (e: NoSuchFileException) { return true }
        catch (e: Exception) { failures[p] = reason(p, e); return false }
    }

    var cancelled = false
    try {
        items.forEachIndexed { i, item -> remove(item); progress(i + 1) }
    } catch (e: Cancelled) { cancelled = true }

    // Comprobación final, cuando ya se procesó todo.
    val pending = items.filterNot { gone(it) }
    failures.keys.removeAll { gone(it) }
    val explained = HashSet<Path>()
    failures.keys.forEach { var p: Path? = it; while (p != null && explained.add(p)) p = p.parent }
    for (p in pending) if (p !in explained) failures[p] =
        if (cancelled) "no se terminó de eliminar porque se canceló"
        else "volvió a aparecer después de eliminarlo"
    return DeleteReport(items.size, pending, failures.map { DeleteFailure(it.key, it.value) }, removed, cancelled)
}
