package app.duofiles.core.files

import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes

/** [state]: 'D' descarga presente, 'G' ya no está, 'I' creado por Dúo Files (no es descarga). */
data class Download(val path: Path, val added: Long, val size: Long, val state: Char)

private val partial = listOf(".crdownload", ".part", ".partial", ".tmp", ".download", ".temp")
private val skipped = setOf("Sent", "Private", "WhatsApp Voice Notes", "WhatsApp Stickers")

/** Historial de lo que aparece en las carpetas de descarga. Se guarda en [store]. */
class DownloadLog(private val store: Path, private val roots: List<Path>) {
    private val items = LinkedHashMap<Path, Download>()

    init {
        if (Files.exists(store)) Files.readAllLines(store).forEach { line ->
            runCatching {
                val (state, added, size, name) = line.split('\t')
                val path = Paths.get(URLDecoder.decode(name, "UTF-8"))
                items[path] = Download(path, added.toLong(), size.toLong(), state[0])
            }
        }
    }

    private fun files(): Map<Path, BasicFileAttributes> {
        val found = LinkedHashMap<Path, BasicFileAttributes>()
        roots.filter { Files.isDirectory(it) }.forEach { root ->
            Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(d: Path, a: BasicFileAttributes): FileVisitResult {
                    val name = d.fileName.toString()
                    return if (d != root && (name.startsWith(".") || name in skipped)) FileVisitResult.SKIP_SUBTREE
                    else FileVisitResult.CONTINUE
                }
                override fun visitFile(f: Path, a: BasicFileAttributes): FileVisitResult {
                    val name = f.fileName.toString()
                    if (!name.startsWith(".") && !isBackupName(name) && partial.none { name.endsWith(it, true) }) found[f] = a
                    return FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(f: Path, e: IOException) = FileVisitResult.CONTINUE
            })
        }
        return found
    }

    /** Anota lo nuevo y actualiza lo que desapareció. Devuelve las rutas presentes en las carpetas. */
    @Synchronized fun scan(date: (Path) -> Long?): Set<Path> {
        val found = files()
        for (d in items.values.toList()) {
            val there = Files.exists(d.path)
            if (!there && d.state == 'I') items.remove(d.path)
            else if (!there) items[d.path] = d.copy(state = 'G')
            else if (d.state != 'I') items[d.path] = d.copy(state = 'D', size = Files.size(d.path),
                added = if (d.state == 'G') date(d.path) ?: Files.getLastModifiedTime(d.path).toMillis() else maxOf(d.added, Files.getLastModifiedTime(d.path).toMillis()))
        }
        for ((path, a) in found) if (path !in items)
            items[path] = Download(path, date(path) ?: a.lastModifiedTime().toMillis(), a.size(), 'D')
        save()
        return found.keys
    }

    /** Lo que apareció durante una operación propia (copiar, extraer…) no es una descarga. */
    @Synchronized fun internal(before: Set<Path>) {
        for ((path, a) in files()) {
            if (path in before) continue
            val old = items[path]
            if (old == null || old.state == 'G') items[path] = Download(path, 0, a.size(), 'I')
        }
        save()
    }

    /** Mover o renombrar dentro de la app: el registro sigue al archivo o a la carpeta. */
    @Synchronized fun relocate(from: Path, to: Path) {
        if (Files.exists(from) || !Files.exists(to)) return
        for (d in items.values.filter { it.path.startsWith(from) }) {
            items.remove(d.path)
            val next = if (d.path == from) to else to.resolve(from.relativize(d.path))
            items[next] = d.copy(path = next)
        }
        save()
    }

    @Synchronized fun downloads() = items.values.filter { it.state == 'D' }.sortedByDescending { it.added }
    @Synchronized fun gone() = items.values.filter { it.state == 'G' }.sortedByDescending { it.added }
    @Synchronized fun forgetGone() { items.values.removeAll { it.state == 'G' }; save() }

    private fun save() {
        val temp = store.resolveSibling("${store.fileName}.tmp")
        Files.write(temp, items.values.map { "${it.state}\t${it.added}\t${it.size}\t${URLEncoder.encode(it.path.toString(), "UTF-8")}" })
        Files.move(temp, store, StandardCopyOption.REPLACE_EXISTING)
    }
}
