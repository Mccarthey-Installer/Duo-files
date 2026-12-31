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
