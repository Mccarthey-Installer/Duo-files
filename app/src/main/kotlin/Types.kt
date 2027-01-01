package app.duofiles.manager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import android.os.TransactionTooLargeException
import android.widget.Toast
import androidx.core.content.FileProvider
import app.duofiles.core.files.commonMime
import java.nio.file.Path

enum class Kind { TEXT, IMAGE, MEDIA, PDF }

val Path.name get() = fileName.toString()
val Path.ext get() = name.substringAfterLast('.', "").lowercase()

fun kindOf(path: Path): Kind? = when (path.ext) {
    "txt", "sh", "bash", "json", "conf", "xml", "yaml", "yml", "log", "md", "ini", "cfg", "properties", "csv", "html", "kt", "java", "py", "js", "css" -> Kind.TEXT
    "jpg", "jpeg", "png", "webp", "gif", "bmp" -> Kind.IMAGE
    "mp4", "mkv", "webm", "3gp", "mov", "mp3", "wav", "flac", "aac", "m4a", "ogg" -> Kind.MEDIA
    "pdf" -> Kind.PDF
    else -> null
}

private fun mime(p: Path) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(p.ext) ?: "*/*"
private fun uri(c: Context, p: Path) = FileProvider.getUriForFile(c, "app.duofiles.manager.files", p.toFile())
private fun launch(c: Context, i: () -> Intent): Boolean = try { c.startActivity(i()); true }
    catch (e: Exception) {
        val text = if (e.cause is TransactionTooLargeException)
            "Son demasiados archivos para que Android los envíe juntos. No se envió ninguno; podés comprimirlos en un ZIP."
        else "No se pudo completar: ${e.message}"
        Toast.makeText(c, text, Toast.LENGTH_LONG).show(); false
    }

fun openWith(c: Context, p: Path) = launch(c) {
    Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri(c, p), mime(p))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Abrir con")
}

fun share(c: Context, files: List<Path>) = launch(c) {
    val uris = ArrayList(files.map { uri(c, it) })
    val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
    send.type = commonMime(files.map { mime(it) })
    if (uris.size == 1) send.putExtra(Intent.EXTRA_STREAM, uris[0]) else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    Intent.createChooser(send, "Compartir")
}

fun copyToClipboard(c: Context, paths: List<Path>) {
    val result = runCatching {
        val files = paths.filter { !it.toFile().isDirectory }
        val clip = ClipData.newUri(c.contentResolver, files.first().name, uri(c, files.first()))
        files.drop(1).forEach { clip.addItem(ClipData.Item(uri(c, it))) }
        (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
    }
    Toast.makeText(c, if (result.isSuccess) "Copiado al portapapeles" else "No se pudo copiar al portapapeles", Toast.LENGTH_SHORT).show()
}
