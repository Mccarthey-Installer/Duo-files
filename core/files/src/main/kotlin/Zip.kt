package app.duofiles.core.files

import java.nio.file.*
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod

/** null si la contraseña sirve para comprimir; si no, el motivo. No se recorta ni se altera. */
fun passwordError(password: String, confirmation: String): String? = when {
    password.isEmpty() -> "Escribí la contraseña"
    confirmation.isEmpty() -> "Repetí la contraseña"
    password != confirmation -> "Las contraseñas no coinciden"
    else -> null
}

/**
 * Crea un ZIP (AES-256 si hay clave) y, con clave, lo vuelve a leer antes de publicarlo.
 * Si reemplaza un ZIP anterior, este queda como .bak. Si falla o se cancela no deja restos.
 */
fun compress(sources: List<Path>, output: Path, password: String = "", overwrite: Boolean = false,
             cancelled: () -> Boolean = { false }) {
    require(sources.isNotEmpty()) { "Nada que comprimir" }
    val outDir = output.parent.toRealPath()
    val target = outDir.resolve(output.fileName)
    sources.forEach {
        val real = it.parent.toRealPath().resolve(it.fileName)
        require(!outDir.startsWith(real)) { "No se puede guardar el ZIP dentro de la carpeta comprimida" }
        require(real != target) { "El ZIP no puede reemplazar a su propio origen" }
    }
    if (!overwrite && Files.exists(target)) throw FileAlreadyExistsException(target.toString())
    require(!Files.isDirectory(target)) { "Ya hay una carpeta con ese nombre" }
    // Las carpetas no se cifran: sin archivos dentro, la contraseña no protegería nada.
    require(password.isEmpty() || hasFiles(sources)) { "No hay archivos que proteger con contraseña" }
    val temp = Files.createTempFile(outDir, ".duo-", ".tmp")
    try {
        ZipOutputStream(Files.newOutputStream(temp), password.takeIf { it.isNotEmpty() }?.toCharArray()).use { zip ->
            val buffer = ByteArray(64 * 1024)
            fun check() { if (cancelled()) throw Cancelled() }
            // Dos elementos de carpetas distintas pueden llamarse igual: dentro del ZIP se numeran.
            val used = HashSet<String>()
            for (source in sources) Files.walk(source).use { walk ->
                val name = source.fileName.toString()
                val dot = name.lastIndexOf('.').takeIf { it > 0 && !Files.isDirectory(source) } ?: name.length
                val top = generateSequence(1) { it + 1 }
                    .map { if (it == 1) name else "${name.substring(0, dot)} ($it)${name.substring(dot)}" }
                    .first { used.add(it.lowercase()) }
                for (p in walk.iterator()) {
                    check()
                    val dir = Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
                    if (!dir && !Files.isRegularFile(p)) continue
                    val params = ZipParameters()
                    val inside = source.relativize(p).toString()
                    params.fileNameInZip = (if (inside.isEmpty()) top else "$top/$inside") + if (dir) "/" else ""
                    params.lastModifiedFileTime = Files.getLastModifiedTime(p).toMillis()
                    if (dir) { params.compressionMethod = CompressionMethod.STORE; params.entrySize = 0 }
                    else if (password.isNotEmpty()) { params.isEncryptFiles = true; params.encryptionMethod = EncryptionMethod.AES }
                    zip.putNextEntry(params)
                    if (!dir) Files.newInputStream(p).use { input ->
                        while (true) { check(); val n = input.read(buffer); if (n < 0) break; zip.write(buffer, 0, n) }
                    }
                    zip.closeEntry()
                }
            }
        }
        if (password.isNotEmpty()) verifyEncrypted(temp, password, cancelled)
        publishKeepingBackup(temp, target)
    } finally { Files.deleteIfExists(temp) }
}

fun hasFiles(sources: List<Path>) = sources.any { source ->
    Files.walk(source).use { walk -> walk.anyMatch { Files.isRegularFile(it) } }
}

private fun verifyEncrypted(zip: Path, password: String, cancelled: () -> Boolean) {
    ZipFile(zip.toFile(), password.toCharArray()).use { file ->
        val buffer = ByteArray(64 * 1024)
        for (header in file.fileHeaders) {
            if (header.isDirectory) continue
            if (!header.isEncrypted) throw java.io.IOException("Un archivo quedó sin cifrar: ${header.fileName}")
            file.getInputStream(header).use { input ->
                while (input.read(buffer) >= 0) if (cancelled()) throw Cancelled()
            }
        }
    }
}

/** Extrae en una carpeta nueva dentro de destDir; no pisa nada ni deja restos si falla. */
fun extract(zip: Path, destDir: Path, password: String = "", cancelled: () -> Boolean = { false }): Path {
    val temp = Files.createTempDirectory(destDir, ".duo-")
    try {
        ZipFile(zip.toFile(), password.toCharArray()).use { file ->
            val buffer = ByteArray(64 * 1024)
            for (header in file.fileHeaders) {
                if (cancelled()) throw Cancelled()
                val out = temp.resolve(header.fileName).normalize()
                require(out.startsWith(temp) && out != temp) { "El ZIP contiene una ruta no segura" }
                if (header.isDirectory) { Files.createDirectories(out); continue }
                require(!header.isEncrypted || password.isNotEmpty()) { "Este ZIP necesita clave" }
                Files.createDirectories(out.parent)
                file.getInputStream(header).use { input ->
                    Files.newOutputStream(out).use { output ->
                        while (true) {
                            if (cancelled()) throw Cancelled()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                        }
                    }
                }
            }
        }
        val base = zip.fileName.toString().substringBeforeLast('.').ifBlank { "extraido" }
        val target = generateSequence(1) { it + 1 }
            .map { destDir.resolve(if (it == 1) base else "$base ($it)") }
            .first { !Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
        return Files.move(temp, target)
    } catch (e: net.lingala.zip4j.exception.ZipException) {
        throw java.io.IOException(if (e.type == net.lingala.zip4j.exception.ZipException.Type.WRONG_PASSWORD)
            "Clave incorrecta" else "No se pudo extraer: ${e.message}")
    } finally { if (Files.exists(temp)) FileOps().delete(temp) }
}
