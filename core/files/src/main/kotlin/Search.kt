package app.duofiles.core.files

import java.io.IOException
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.text.Normalizer

private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

/** Coincidencia solo al principio del nombre, sin distinguir mayúsculas. */
fun matchesPrefix(name: String, prefix: String): Boolean =
    prefix.isNotEmpty() && norm(name).startsWith(norm(prefix), ignoreCase = true)

/** Recorre root y entrega lotes. Omite lo que no se puede leer y no sigue enlaces. */
fun indexTree(root: Path, cancelled: () -> Boolean, batch: (List<Entry>) -> Unit) {
    var pending = ArrayList<Entry>()
    fun add(p: Path, a: BasicFileAttributes) {
        if (p == root) return
        pending.add(Entry(p, a.isDirectory, a.size(), a.lastModifiedTime().toMillis()))
        if (pending.size >= 1000) { batch(pending); pending = ArrayList() }
    }
    fun next() = if (cancelled()) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
    Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(d: Path, a: BasicFileAttributes): FileVisitResult { add(d, a); return next() }
        override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult { add(f, a); return next() }
        override fun visitFileFailed(f: Path, e: IOException) = next()
        override fun postVisitDirectory(d: Path, e: IOException?) = next()
    })
    if (pending.isNotEmpty() && !cancelled()) batch(pending)
}

/** Prefijo; si empieza con punto, también por extensión (".apk"). */
fun matchesQuery(name: String, query: String): Boolean =
    matchesPrefix(name, query) || (query.length > 1 && query.startsWith(".") && name.endsWith(query, ignoreCase = true))

/** true si los primeros 8 KB no tienen bytes nulos. */
fun looksLikeText(path: Path): Boolean = try {
    Files.newInputStream(path).use { input ->
        val buffer = ByteArray(8192)
        val n = input.read(buffer)
        (0 until n).none { buffer[it] == 0.toByte() }
    }
} catch (e: IOException) { false }

enum class SearchFilter(val label: String, private vararg val extensions: String) {
    FOLDERS("Carpetas"),
    APPS("Apps", "apk", "apks", "xapk"),
    MUSIC("Música", "mp3", "wav", "flac", "aac", "m4a", "ogg", "opus"),
    IMAGES("Imágenes", "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic"),
    VIDEOS("Videos", "mp4", "mkv", "webm", "3gp", "mov", "avi"),
    DOCUMENTS("Documentos", "pdf", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "csv", "md"),
    COMPRESSED("Comprimidos", "zip", "rar", "7z", "tar", "gz");

    fun accepts(name: String, isDirectory: Boolean) =
        if (this == FOLDERS) isDirectory else !isDirectory && name.substringAfterLast('.', "").lowercase() in extensions
}

/**
 * Nombre por el principio (archivos y carpetas), o tipo: ".mp3" o "mp3" traen todos los mp3.
 * Con un filtro y sin texto se muestra todo lo de ese tipo.
 */
fun matchesSearch(name: String, isDirectory: Boolean, query: String, filter: SearchFilter? = null): Boolean {
    if (filter != null && !filter.accepts(name, isDirectory)) return false
    if (query.isEmpty()) return filter != null
    return matchesQuery(name, query) || (!isDirectory && name.substringAfterLast('.', "").equals(query, ignoreCase = true))
}

class SearchHits(val folders: List<Entry>, val files: List<Entry>)

/** Archivos sueltos (recientes primero); una carpeta solo sale si ella misma coincide. */
fun searchHits(index: List<Entry>, query: String, filter: SearchFilter? = null): SearchHits {
    val (folders, files) = index.filter { matchesSearch(it.path.fileName.toString(), it.isDirectory, query, filter) }
        .partition { it.isDirectory }
    return SearchHits(folders.sortedBy { it.path.fileName.toString().lowercase() }, files.sortedByDescending { it.modified })
}

/** La categoría solo aplica sin texto: al escribir se busca en todo lo indexado. */
fun activeFilter(query: String, filter: SearchFilter?): SearchFilter? = if (query.isEmpty()) filter else null

/** Archivos que se muestran con el icono azul de documento. */
fun usesDocIcon(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in setOf("html", "htm", "sh")

/** Contador del buscador dentro de un archivo; [current] es -1 si no hay ninguna marcada. */
fun matchLabel(current: Int, total: Int): String =
    if (total == 0) "Sin resultados" else if (current < 0) "$total" else "${current + 1}/$total"

/** Oculto: él o alguna carpeta que lo contiene, a partir de [base], empieza con punto. */
fun isHidden(path: Path, base: Path): Boolean =
    (if (path.startsWith(base)) base.relativize(path) else path).any { it.toString().startsWith(".") }
