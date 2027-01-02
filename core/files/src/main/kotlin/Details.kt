package app.duofiles.core.files

import java.io.IOException
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** "843B", "28.37K", "6.57M", "1.20G". */
fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "${bytes}B"
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < 2) { value /= 1024; unit++ }
    return String.format(Locale.US, "%.2f%c", value, "KMG"[unit])
}

/** "26-12-31 21:51  6.57M". El espacio fijo evita que la fecha se separe de la hora. */
fun detailLine(modified: Long, size: Long?, zone: TimeZone = TimeZone.getDefault()): String {
    val date = SimpleDateFormat("yy-MM-dd\u00a0HH:mm", Locale.US).apply { timeZone = zone }.format(Date(modified))
    return date + "  " + (size?.let { formatSize(it) } ?: "…")
}

/** Suma de los archivos de la carpeta. No sigue enlaces y omite lo que no se puede leer. */
fun folderSize(dir: Path, cancelled: () -> Boolean = { false }): Long {
    var total = 0L
    fun next() = if (cancelled()) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
    Files.walkFileTree(dir, object : SimpleFileVisitor<Path>() {
        override fun preVisitDirectory(d: Path, a: BasicFileAttributes) = next()
        override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult {
            if (a.isRegularFile) total += a.size()
            return next()
        }
        override fun visitFileFailed(f: Path, e: IOException) = next()
        override fun postVisitDirectory(d: Path, e: IOException?) = next()
    })
    if (cancelled()) throw Cancelled()
    return total
}

/** Número de elementos directos (archivos + carpetas) dentro de la carpeta. */
fun folderChildCount(dir: Path, hideHidden: Boolean = false): Int = try {
    Files.newDirectoryStream(dir).use { all -> all.count { !hideHidden || !it.fileName.toString().startsWith(".") } }
} catch (_: Exception) { 0 }
