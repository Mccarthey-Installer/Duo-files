package app.duofiles.core.files

import java.io.IOException
import java.nio.file.*
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException

/** Elemento dentro de un ZIP. path usa "/" y no termina en "/". */
data class ZipItem(val path: String, val isDirectory: Boolean, val size: Long, val modified: Long) {
    val name get() = path.substringAfterLast('/')
    val parent get() = path.substringBeforeLast('/', "")
}

fun zipEncrypted(zip: Path): Boolean = ZipFile(zip.toFile()).use { file ->
    if (!file.isValidZipFile) throw IOException("El ZIP está dañado o no es un ZIP")
    file.fileHeaders.any { it.isEncrypted }
}

/** Lee entero el archivo cifrado más pequeño: si abre sin errores, la clave es la correcta. */
fun zipPasswordWorks(zip: Path, password: String): Boolean = try {
    ZipFile(zip.toFile(), password.toCharArray()).use { file ->
        val header = file.fileHeaders.filter { it.isEncrypted && !it.isDirectory }.minByOrNull { it.uncompressedSize }
        if (header != null) file.getInputStream(header).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (input.read(buffer) >= 0) { }
        }
        true
    }
} catch (e: IOException) { false }

/** Todo el contenido, incluidas las carpetas que el ZIP no declara. */
fun listZip(zip: Path): List<ZipItem> = ZipFile(zip.toFile()).use { file ->
    val items = LinkedHashMap<String, ZipItem>()
    for (h in file.fileHeaders) {
        val parts = h.fileName.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { it == ".." || it == "." }) continue
        val time = h.lastModifiedTimeEpoch
        for (i in 1 until parts.size) {
            val dir = parts.subList(0, i).joinToString("/")
            items.getOrPut(dir) { ZipItem(dir, true, 0, time) }
        }
        val path = parts.joinToString("/")
        items[path] = ZipItem(path, h.isDirectory, if (h.isDirectory) 0 else h.uncompressedSize, time)
    }
    items.values.toList()
}

/** Hijos directos de una carpeta del ZIP ("" es la raíz); las carpetas con la suma de su peso. */
fun zipChildren(items: List<ZipItem>, dir: String): List<ZipItem> =
    items.filter { it.parent == dir }.map { child ->
        if (!child.isDirectory) child
        else child.copy(size = items.filter { !it.isDirectory && it.path.startsWith(child.path + "/") }.sumOf { it.size })
    }.sortedWith(compareBy<ZipItem> { !it.isDirectory }.thenBy { it.name.lowercase() })

/** Extrae un archivo o carpeta del ZIP dentro de destDir sin pisar nada. */
fun extractItem(zip: Path, item: ZipItem, destDir: Path, password: String = "", cancelled: () -> Boolean = { false }): Path {
    val work = Files.createTempDirectory(destDir, ".duo-")
    try {
        val root = work.resolve("x")
        if (item.isDirectory) Files.createDirectory(root)
        ZipFile(zip.toFile(), password.toCharArray()).use { file ->
            val buffer = ByteArray(64 * 1024)
            for (header in file.fileHeaders) {
                val path = header.fileName.split('/').filter { it.isNotEmpty() }.joinToString("/")
                val out = when {
                    !item.isDirectory && path == item.path && !header.isDirectory -> root
                    item.isDirectory && path.startsWith(item.path + "/") ->
                        root.resolve(path.removePrefix(item.path + "/")).normalize()
                    else -> continue
                }
                require(out.startsWith(root)) { "El ZIP contiene una ruta no segura" }
                if (header.isDirectory) { Files.createDirectories(out); continue }
                Files.createDirectories(out.parent)
                file.getInputStream(header).use { input ->
                    Files.newOutputStream(out).use { output ->
                        while (true) {
                            if (cancelled()) throw Cancelled()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            advance(n.toLong())
                        }
                    }
                }
            }
        }
        if (!Files.exists(root)) throw IOException("No se encontró dentro del ZIP: ${item.path}")
        require(item.name != "." && item.name != "..") { "Nombre no válido" }
        val dot = item.name.lastIndexOf('.').takeIf { it > 0 && !item.isDirectory } ?: item.name.length
        val target = generateSequence(1) { it + 1 }
            .map { destDir.resolve(if (it == 1) item.name else "${item.name.take(dot)} ($it)${item.name.drop(dot)}") }
            .first { !Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
        return Files.move(root, target)
    } catch (e: ZipException) {
        throw IOException(if (e.type == ZipException.Type.WRONG_PASSWORD) "Clave incorrecta" else "No se pudo extraer: ${e.message}")
    } finally { FileOps().delete(work) }
}

/** Quita archivos o carpetas del ZIP; el anterior queda como .bak. */
fun removeZipEntries(zip: Path, paths: List<String>) {
    val temp = Files.createTempFile(zip.parent, ".duo-", ".tmp")
    try {
        Files.newInputStream(zip).use { input ->
            Files.newOutputStream(temp).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    advance(n.toLong())
                }
            }
        }
        ZipFile(temp.toFile()).use { file ->
            val names = file.fileHeaders.map { it.fileName }.filter { name ->
                val path = name.split('/').filter { it.isNotEmpty() }.joinToString("/")
                paths.any { path == it || path.startsWith("$it/") }
            }
            val monitor = file.progressMonitor
            followProgress({ monitor.workCompleted }) { file.removeFiles(names) }
        }
        publishKeepingBackup(temp, zip)
    } finally { Files.deleteIfExists(temp) }
}
