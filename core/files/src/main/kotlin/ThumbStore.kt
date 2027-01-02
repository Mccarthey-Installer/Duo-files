package app.duofiles.core.files

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.FileTime
import java.security.MessageDigest

/** Miniaturas ya generadas, guardadas en disco para no volver a crearlas. Borra las menos usadas al pasar de [maxBytes]. */
class ThumbStore(private val dir: Path, private val maxBytes: Long) {
    private var writes = 0

    private fun file(key: String): Path = dir.resolve(
        MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })

    fun read(key: String): ByteArray? = runCatching {
        val file = file(key)
        Files.readAllBytes(file).also { Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis())) }
    }.getOrNull()

    /** Si falla (sin espacio, por ejemplo) no pasa nada: la miniatura se generará otra vez. */
    fun write(key: String, bytes: ByteArray) {
        runCatching {
            Files.createDirectories(dir)
            // Temporal y renombrado: nunca queda una miniatura a medias.
            val temp = Files.createTempFile(dir, "nueva", null)
            try {
                Files.write(temp, bytes)
                Files.move(temp, file(key), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally { Files.deleteIfExists(temp) }
        }
        if (synchronized(this) { ++writes % 200 == 0 }) trim()
    }

    @Synchronized fun trim() {
        runCatching {
            val files = Files.list(dir).use { s -> s.iterator().asSequence().toList() }
                .map { Triple(it, Files.size(it), Files.getLastModifiedTime(it).toMillis()) }
            var total = files.sumOf { it.second }
            for ((file, size, _) in files.sortedBy { it.third }) {
                if (total <= maxBytes) break
                Files.deleteIfExists(file)
                total -= size
            }
        }
    }
}
