package app.duofiles.core.files

import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

/** [state]: 'D' descarga presente, 'G' ya no está, 'I' creado por Dúo Files (no es descarga). */
data class Download(val path: Path, val added: Long, val size: Long, val state: Char,
    /** Fecha interna del archivo, solo para saber si lo reescribieron. null = historial antiguo. */
    val modified: Long? = null)

/** Margen entre relojes al comparar fechas del mismo teléfono. */
private const val TOLERANCE = 120_000L

/**
 * Último cambio anotado por el sistema. A diferencia de la fecha de modificación, ninguna app puede
 * fijarlo: lo extraído de un ZIP conserva la hora del ZIP (GitHub la guarda en UTC).
 */
fun changeTime(path: Path): Long? = runCatching { (Files.getAttribute(path, "unix:ctime") as FileTime).toMillis() }.getOrNull()

private val partial = listOf(".crdownload", ".part", ".partial", ".tmp", ".download", ".temp")
private val skipped = setOf("Sent", "Private", "WhatsApp Voice Notes", "WhatsApp Stickers")

/** ¿La app que pide el archivo admite este tipo? Acepta comodines como «imagen». */
fun mimeAccepted(mime: String, accepted: List<String>) = accepted.any {
    it == "*/*" || it.equals(mime, true) || (it.endsWith("/*") && mime.startsWith(it.dropLast(1), true))
}

/** Historial de lo que aparece en las carpetas de descarga. Se guarda en [store]. */
class DownloadLog(private val store: Path, private val roots: List<Path>,
    /** El selector de archivos consulta sin escribir, para no pisar el historial de la app. */
    private val readOnly: Boolean = false) {
    private val items = LinkedHashMap<Path, Download>()
    /** Copia de solo lectura: la pantalla la consulta sin esperar a que termine un recorrido. */
    @Volatile private var view = emptyList<Download>()
    private var written: List<String>? = null

    init {
        if (Files.exists(store)) Files.readAllLines(store).forEach { line ->
            runCatching {
                val fields = line.split('\t')
                val (state, added, size, name) = fields
                val path = Paths.get(URLDecoder.decode(name, "UTF-8"))
                items[path] = Download(path, added.toLong(), size.toLong(), state[0], fields.getOrNull(4)?.toLong())
            }
        }
        view = items.values.toList()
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

    fun scan(date: (Path) -> Long?): Set<Path> = scan(date, ::changeTime)

    /**
     * Anota lo nuevo y actualiza lo que desapareció. Devuelve las rutas presentes en las carpetas.
     * [date] es cuándo Android registró el archivo y [changed] su último cambio según el sistema.
     */
    @Synchronized fun scan(date: (Path) -> Long?, changed: (Path) -> Long?, now: () -> Long = System::currentTimeMillis): Set<Path> {
        val found = files()
        val time = now()
        fun arrival(path: Path, modified: Long): Long {
            val system = changed(path)
            val limit = minOf(system ?: time, time)
            return date(path)?.takeIf { it > 0 && it <= limit + TOLERANCE } ?: minOf(system ?: modified, time)
        }
        for (d in items.values.toList()) {
            // Lo recorrido ya trae sus datos: no se vuelve a preguntar al disco por cada archivo.
            val a = found[d.path] ?: runCatching { Files.readAttributes(d.path, BasicFileAttributes::class.java) }.getOrNull()
            if (a == null) {
                if (d.state == 'I') items.remove(d.path) else items[d.path] = d.copy(state = 'G')
                continue
            }
            if (d.state == 'I') continue
            val modified = a.lastModifiedTime().toMillis()
            val rewritten = if (d.modified == null) modified > d.added else modified != d.modified || a.size() != d.size
            val added = when {
                d.state == 'G' -> arrival(d.path, modified)
                rewritten -> minOf(changed(d.path) ?: modified, time)
                // Historial antiguo: una hora tomada del archivo y posterior a lo que vio el sistema es falsa.
                d.modified == null && (d.added == modified || d.added > time) &&
                    changed(d.path)?.let { d.added > it + TOLERANCE } == true -> arrival(d.path, modified)
                else -> d.added
            }
            items[d.path] = Download(d.path, added, a.size(), 'D', modified)
        }
        for ((path, a) in found) if (path !in items) {
            val modified = a.lastModifiedTime().toMillis()
            items[path] = Download(path, arrival(path, modified), a.size(), 'D', modified)
        }
        save()
        return found.keys
    }

    /** Copias y traslados propios: se anotan para que no cuenten como descargas. */
    @Synchronized fun created(paths: List<Path>) {
        for (path in paths) {
            if (roots.none { path.startsWith(it) } || !Files.exists(path)) continue
            Files.walk(path).use { all ->
                all.filter { Files.isRegularFile(it) }.forEach { items[it] = Download(it, 0, Files.size(it), 'I') }
            }
        }
        save()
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

    fun downloads() = view.filter { it.state == 'D' }.sortedByDescending { it.added }
    fun gone() = view.filter { it.state == 'G' }.sortedByDescending { it.added }

    /** El historial guardado, comprobando que los primeros [check] sigan existiendo. */
    fun saved(check: Int) = downloads().filterIndexed { i, d -> i >= check || Files.exists(d.path) }
    @Synchronized fun forgetGone() { items.values.removeAll { it.state == 'G' }; save() }

    private fun save() {
        view = items.values.toList()
        if (readOnly) return
        val lines = view.map { "${it.state}\t${it.added}\t${it.size}\t${URLEncoder.encode(it.path.toString(), "UTF-8")}" +
            (it.modified?.let { m -> "\t$m" } ?: "") }
        if (lines == written) return
        val temp = store.resolveSibling("${store.fileName}.tmp")
        Files.write(temp, lines)
        Files.move(temp, store, StandardCopyOption.REPLACE_EXISTING)
        written = lines
    }
}
