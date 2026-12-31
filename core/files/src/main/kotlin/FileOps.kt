package app.duofiles.core.files

import java.io.IOException
import java.nio.file.*
import java.nio.file.StandardCopyOption.*
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

enum class Conflict { REPLACE, SKIP, KEEP_BOTH }
class Cancelled : IOException("Operación cancelada")

data class Entry(val path: Path, val isDirectory: Boolean, val size: Long, val modified: Long)

/** Operaciones de archivos. Bloqueantes: llamar fuera del hilo principal. */
class FileOps(
    private val useRename: Boolean = true,
    private val cancelled: () -> Boolean = { false },
) {
    fun list(dir: Path): List<Entry> = Files.newDirectoryStream(dir).use { stream ->
        stream.mapNotNull { p ->
            try {
                val a = Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                Entry(p, a.isDirectory, a.size(), a.lastModifiedTime().toMillis())
            } catch (e: NoSuchFileException) { null }
        }.sortedWith(compareBy<Entry> { !it.isDirectory }.thenBy { it.path.fileName.toString().lowercase() })
    }

    fun createDir(parent: Path, name: String): Path = Files.createDirectory(child(parent, name))

    fun rename(source: Path, name: String): Path {
        val target = child(source.parent, name)
        if (exists(target)) throw FileAlreadyExistsException(target.toString())
        return Files.move(source, target)
    }

    fun delete(path: Path) {
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult {
                check(); Files.delete(f); return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(d: Path, e: IOException?): FileVisitResult {
                if (e != null) throw e
                Files.delete(d); return FileVisitResult.CONTINUE
            }
        })
    }

    /** Devuelve el destino, o null si se omitió. */
    fun copy(source: Path, destDir: Path, conflict: Conflict): Path? {
        val target = resolve(source, destDir, conflict) ?: return null
        val temp = destDir.resolve(".duo-${UUID.randomUUID()}.tmp")
        try {
            copyTree(source, temp)
            publish(temp, target)
        } finally {
            if (exists(temp)) FileOps().delete(temp)
        }
        return target
    }

    fun move(source: Path, destDir: Path, conflict: Conflict): Path? {
        if (source.parent.toRealPath() == destDir.toRealPath()) return source
        val target = resolve(source, destDir, conflict) ?: return null
        if (useRename && !exists(target)) {
            try {
                return Files.move(source, target, ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) { /* otro volumen: copiar */ }
        }
        val temp = destDir.resolve(".duo-${UUID.randomUUID()}.tmp")
        try {
            copyTree(source, temp)
            verify(source, temp)
            publish(temp, target)
        } finally {
            if (exists(temp)) FileOps().delete(temp)
        }
        delete(source)
        return target
    }

    private fun resolve(source: Path, destDir: Path, conflict: Conflict): Path? {
        val real = source.parent.toRealPath().resolve(source.fileName)
        val dir = destDir.toRealPath()
        require(!dir.startsWith(real)) { "No se puede copiar una carpeta dentro de sí misma" }
        val name = source.fileName.toString()
        val target = dir.resolve(name)
        if (!exists(target)) return target
        return when (conflict) {
            Conflict.SKIP -> null
            Conflict.REPLACE -> if (real.startsWith(target)) null else target
            Conflict.KEEP_BOTH -> {
                val dot = name.lastIndexOf('.').takeIf { it > 0 && !Files.isDirectory(source) } ?: name.length
                generateSequence(2) { it + 1 }
                    .map { dir.resolve("${name.substring(0, dot)} ($it)${name.substring(dot)}") }
                    .first { !exists(it) }
            }
        }
    }

    /** Reemplaza sin perder el original si falla el último paso. */
    private fun publish(temp: Path, target: Path) {
        if (!exists(target)) { Files.move(temp, target); return }
        val backup = target.resolveSibling(".duo-${UUID.randomUUID()}.bak")
        Files.move(target, backup)
        try { Files.move(temp, target) }
        catch (e: IOException) { Files.move(backup, target); throw e }
        FileOps().delete(backup)
    }

    private fun copyTree(source: Path, target: Path) {
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(d: Path, a: BasicFileAttributes): FileVisitResult {
                check(); Files.createDirectory(target.resolve(source.relativize(d)))
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult {
                val out = if (f == source) target else target.resolve(source.relativize(f))
                Files.newInputStream(f).use { i -> Files.newOutputStream(out).use { o ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        check()
                        val n = i.read(buffer)
                        if (n < 0) break
                        o.write(buffer, 0, n)
                    }
                } }
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun verify(source: Path, copy: Path) {
        Files.walk(source).use { paths ->
            paths.filter { Files.isRegularFile(it) }.forEach {
                val other = if (it == source) copy else copy.resolve(source.relativize(it))
                if (!same(it, other)) throw IOException("La copia no coincide: $it")
            }
        }
    }

    private fun same(a: Path, b: Path): Boolean = Files.size(a) == Files.size(b) &&
        Files.newInputStream(a).buffered().use { x -> Files.newInputStream(b).buffered().use { y ->
            var c: Int
            do { c = x.read() } while (c == y.read() && c >= 0)
            c < 0
        } }

    private fun child(parent: Path, name: String): Path {
        require(name.isNotBlank() && name != "." && name != ".." && '/' !in name) { "Nombre no válido" }
        return parent.resolve(name)
    }
    private fun exists(p: Path) = Files.exists(p, LinkOption.NOFOLLOW_LINKS)
    private fun check() { if (cancelled()) throw Cancelled() }
}
