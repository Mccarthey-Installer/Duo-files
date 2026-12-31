package app.duofiles.core.files

import java.nio.file.*
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod

fun validZipPassword(p: String) = p.isEmpty() || Regex("[0-9]{2,10}").matches(p)

/** Crea un ZIP (AES-256 si hay clave). Si falla o se cancela no deja restos. */
fun compress(sources: List<Path>, output: Path, password: String = "", overwrite: Boolean = false,
             cancelled: () -> Boolean = { false }) {
    require(sources.isNotEmpty()) { "Nada que comprimir" }
    require(validZipPassword(password)) { "La clave debe tener de 2 a 10 dígitos" }
    val outDir = output.parent.toRealPath()
    val target = outDir.resolve(output.fileName)
    sources.forEach {
        val real = it.parent.toRealPath().resolve(it.fileName)
        require(!outDir.startsWith(real)) { "No se puede guardar el ZIP dentro de la carpeta comprimida" }
        require(real != target) { "El ZIP no puede reemplazar a su propio origen" }
    }
    if (!overwrite && Files.exists(target)) throw FileAlreadyExistsException(target.toString())
    val temp = Files.createTempFile(outDir, ".duo-", ".tmp")
    try {
        ZipOutputStream(Files.newOutputStream(temp), password.takeIf { it.isNotEmpty() }?.toCharArray()).use { zip ->
            val buffer = ByteArray(64 * 1024)
            fun check() { if (cancelled()) throw Cancelled() }
            for (source in sources) Files.walk(source).use { walk ->
                for (p in walk.iterator()) {
                    check()
                    val dir = Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
                    if (!dir && !Files.isRegularFile(p)) continue
                    val params = ZipParameters()
                    params.fileNameInZip = source.parent.relativize(p).toString() + if (dir) "/" else ""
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
        Files.move(temp, target, REPLACE_EXISTING)
    } finally { Files.deleteIfExists(temp) }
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
