package app.duofiles.core.files

import java.io.IOException
import java.nio.file.*
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

/*
 * Política de respaldos: nunca se sobrescribe ni se borra solo un .bak.
 *   archivo.json.bak      el primer respaldo (el original)
 *   archivo.json~2.bak    el estado anterior a la siguiente modificación, etc.
 * Si el respaldo más reciente ya tiene el mismo contenido, no se crea otro.
 */

private val BACKUP = Regex("^(.+?)(~\\d+)?\\.bak$", RegexOption.IGNORE_CASE)

fun isBackupName(name: String) = BACKUP.matches(name)

/** "a.json.bak" y "a.json~3.bak" -> "a.json"; null si no es un respaldo. */
fun originalName(backupName: String): String? =
    BACKUP.find(backupName)?.groupValues?.get(1)?.takeUnless { it == "." || it == ".." }

private fun exists(p: Path) = Files.exists(p, LinkOption.NOFOLLOW_LINKS)
private fun backupAt(target: Path, n: Int): Path =
    target.resolveSibling(target.fileName.toString() + (if (n == 1) ".bak" else "~$n.bak"))

/** Respaldos existentes de target, del más antiguo al más reciente. */
fun backupsOf(target: Path): List<Path> {
    val parent = target.parent ?: return emptyList()
    val name = target.fileName.toString()
    return Files.newDirectoryStream(parent).use { dir ->
        dir.filter { originalName(it.fileName.toString()) == name }
    }.sortedBy { number(it) }
}

private fun number(backup: Path) =
    BACKUP.find(backup.fileName.toString())?.groupValues?.get(2)?.drop(1)?.toIntOrNull() ?: 1

/** Primer nombre libre posterior a todos los que ya existen. */
fun nextBackupPath(target: Path): Path {
    var n = (backupsOf(target).maxOfOrNull { number(it) } ?: 0) + 1
    while (exists(backupAt(target, n))) n++
    return backupAt(target, n)
}

internal fun sameContent(a: Path, b: Path, read: (Long) -> Unit = {}): Boolean {
    if (!Files.isRegularFile(a) || !Files.isRegularFile(b) || Files.size(a) != Files.size(b)) return false
    Files.newInputStream(a).buffered().use { x ->
        Files.newInputStream(b).buffered().use { y ->
            var pending = 0L
            while (true) {
                val c = x.read()
                if (c != y.read()) return false
                if (c < 0) { read(pending); return true }
                if (++pending == 65536L) { read(pending); pending = 0 }
            }
        }
    }
}

private fun tempIn(dir: Path) = dir.resolve(".duo-${UUID.randomUUID()}.tmp")

/**
 * Copia completa y verificada del archivo antes de modificarlo.
 * Lanza una excepción si no se pudo: quien llama NO debe escribir en el original.
 */
fun createBackup(file: Path): Path {
    require(Files.isRegularFile(file)) { "Solo se respaldan archivos" }
    backupsOf(file).lastOrNull()?.let { if (sameContent(it, file)) return it }
    val temp = tempIn(file.parent)
    try {
        Files.copy(file, temp)
        if (!sameContent(file, temp)) throw IOException("La copia de seguridad no coincide con el original")
        val backup = nextBackupPath(file)
        Files.move(temp, backup)
        return backup
    } catch (e: IOException) {
        throw IOException("No se pudo crear la copia de seguridad; el archivo no se modificó (${e.message})", e)
    } finally { Files.deleteIfExists(temp) }
}

/** Guarda contenido nuevo respaldando antes el anterior. Devuelve el .bak creado o reutilizado. */
fun saveWithBackup(path: Path, bytes: ByteArray): Path? {
    val present = Files.exists(path)
    if (present && Files.size(path) == bytes.size.toLong() && Files.readAllBytes(path).contentEquals(bytes)) return null
    val backup = if (present) createBackup(path) else null
    val temp = tempIn(path.parent)
    try {
        Files.write(temp, bytes)
        Files.move(temp, path, REPLACE_EXISTING, ATOMIC_MOVE)
    } finally { Files.deleteIfExists(temp) }
    return backup
}

/**
 * Pone temp en el lugar de target. Lo que hubiera en target (archivo o carpeta)
 * queda como .bak, salvo que sea un archivo idéntico. Si falla, target no cambia.
 * Devuelve el .bak creado, o null si no hizo falta (no existía o era idéntico).
 */
internal fun publishKeepingBackup(temp: Path, target: Path): Path? {
    if (!exists(target)) { Files.move(temp, target); return null }
    if (sameContent(temp, target)) { Files.move(temp, target, REPLACE_EXISTING); return null }
    val backup = nextBackupPath(target)
    Files.move(target, backup)
    try { Files.move(temp, target) }
    catch (e: IOException) { Files.move(backup, target); throw e }
    return backup
}

/**
 * Restaura el original a partir de un .bak, que se conserva. Si el original ya existe
 * exige replace = true y antes lo guarda como otro .bak.
 */
fun restoreBackup(backup: Path, replace: Boolean = false, cancelled: () -> Boolean = { false }): Path {
    val name = requireNotNull(originalName(backup.fileName.toString())) { "No es una copia de seguridad" }
    val target = backup.resolveSibling(name)
    if (exists(target) && !replace) throw FileAlreadyExistsException(target.toString())
    val temp = tempIn(backup.parent)
    val ops = FileOps(cancelled = cancelled)
    try {
        ops.copyTree(backup, temp)
        ops.verify(backup, temp)
        publishKeepingBackup(temp, target)
    } finally { if (exists(temp)) FileOps().delete(temp) }
    return target
}
