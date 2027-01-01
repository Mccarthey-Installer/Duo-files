package app.duofiles.manager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.system.Os
import androidx.compose.runtime.*
import app.duofiles.core.files.isBackupName
import java.io.File
import java.nio.file.Path
import java.util.UUID

/** ZIP o .bak recibido de «Abrir con», pendiente de mostrarse. Solo se asigna desde la propia app. */
object Incoming {
    var file by mutableStateOf<Path?>(null)
}

class External(val name: String, val isZip: Boolean)

/** null si no es un ZIP ni una copia de seguridad: sigue el visor de siempre. */
fun external(c: Context, intent: Intent): External? {
    val uri = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW } ?: return null
    val shown = if (uri.scheme == "content") runCatching {
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() else null
    val name = (shown ?: uri.lastPathSegment)?.substringAfterLast('/')
        ?.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "archivo"
    if (isBackupName(name)) return External(name, false)
    val zipType = intent.type in setOf("application/zip", "application/x-zip", "application/x-zip-compressed", "multipart/x-zip")
    return if (name.endsWith(".zip", true) || zipType) External(name, true) else null
}

/** La ruta del archivo original en el teléfono, o null si no se puede saber. */
private fun realPath(c: Context, uri: Uri, name: String): File? = runCatching {
    val path = if (uri.scheme == "file") uri.path!!
    else c.contentResolver.openFileDescriptor(uri, "r")!!.use { Os.readlink("/proc/self/fd/${it.fd}") }
    val root = Environment.getExternalStorageDirectory().path
    // Android puede nombrar el mismo almacenamiento de varias maneras.
    val fixed = path.replaceFirst(Regex("^(/mnt/user/\\d+|/mnt/pass_through/\\d+|/data/media)(/emulated)?/0/"), "$root/")
    File(fixed).takeIf { fixed.startsWith("/storage/") && it.isFile && it.canRead() && it.name == name }
}.getOrNull()

/** El original si se puede ubicar; si no, una copia temporal del ZIP. */
fun locate(c: Context, uri: Uri, source: External): Path {
    realPath(c, uri, source.name)?.let { return it.toPath() }
    // Restaurar un .bak necesita su carpeta real: una copia no serviría.
    require(source.isZip) { "No se pudo ubicar la copia de seguridad. Abrila desde Dúo Files, en su carpeta." }
    val base = File(c.cacheDir, "external-zip")
    base.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.deleteRecursively() }
    val folder = File(base, UUID.randomUUID().toString()).apply { mkdirs() }
    val copy = File(folder, if (source.name.endsWith(".zip", true)) source.name else "${source.name}.zip")
    c.contentResolver.openInputStream(uri)!!.use { input -> copy.outputStream().use { input.copyTo(it) } }
    return copy.toPath()
}

/** Muestra lo recibido en el panel activo, igual que si se tocara dentro de la app. */
fun BrowserModel.showIncoming(file: Path) {
    closeSearch(); sharing = null; action = null; zipPrompt = null
    val p = panels[active]
    val temporary = file.startsWith(getApplication<android.app.Application>().cacheDir.toPath())
    if (!temporary) {
        open(p, file.parent)
        p.scrollTo = file.name
    } else closeZip(p)
    p.selected = emptySet()
    if (isBackupName(file.name)) action = Action(Op.MENU, listOf(file), file.parent, panels[1 - active].dir)
    else openZip(p, file)
}
