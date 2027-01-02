package app.duofiles.core.files

import java.nio.file.*
import java.util.concurrent.atomic.AtomicLong
import net.lingala.zip4j.ZipFile

/** Avance real de una operación: [total] es el trabajo (bytes o elementos) y solo suma lo ya hecho. */
class Meter(val total: Long) {
    private val done = AtomicLong()
    @Volatile private var live: (() -> Long)? = null
    fun add(n: Long) { done.addAndGet(n) }
    /** Para tareas que llevan su propia cuenta: se consulta [count] mientras corre [block]. */
    fun follow(count: () -> Long, block: () -> Unit) {
        live = count
        try { block() } finally { live = null; add(count()) }
    }
    /** De 0 a 0,99: el 100 % es cuando la operación de verdad terminó. */
    val fraction get() = if (total <= 0) 0f else ((done.get() + (live?.invoke() ?: 0L)).toFloat() / total).coerceIn(0f, 0.99f)
}

private val current = ThreadLocal<Meter>()

/** Lo que [block] procese en este hilo se suma a [meter]; otros hilos no cuentan. */
fun <T> measured(meter: Meter, block: () -> T): T {
    current.set(meter)
    try { return block() } finally { current.remove() }
}

internal fun advance(n: Long) { current.get()?.add(n) }

internal fun followProgress(count: () -> Long, block: () -> Unit) {
    val meter = current.get()
    if (meter == null) block() else meter.follow(count, block)
}

/** Bytes de los archivos que hay en [path]. */
fun treeBytes(path: Path): Long = Files.walk(path).use { all ->
    all.filter { Files.isRegularFile(it) }.mapToLong { Files.size(it) }.sum()
}

/** Archivos y carpetas que hay en [path], contándose a sí mismo. */
fun treeCount(path: Path): Long = Files.walk(path).use { it.count() }

/** Bytes que saldrán del ZIP: todo, o solo [entry] y lo que contenga. */
fun zipBytes(zip: Path, entry: String? = null): Long = ZipFile(zip.toFile()).use { file ->
    file.fileHeaders.filter {
        val path = it.fileName.split('/').filter { part -> part.isNotEmpty() }.joinToString("/")
        !it.isDirectory && (entry == null || path == entry || path.startsWith("$entry/"))
    }.sumOf { it.uncompressedSize }
}

/** Quitar del ZIP lee el ZIP entero (copia) y reescribe solo lo que se queda. */
fun removeWork(zip: Path, paths: List<String>): Long = Files.size(zip) + ZipFile(zip.toFile()).use { file ->
    file.fileHeaders.filter {
        val path = it.fileName.split('/').filter { part -> part.isNotEmpty() }.joinToString("/")
        paths.none { gone -> path == gone || path.startsWith("$gone/") }
    }.sumOf { it.compressedSize }
}
