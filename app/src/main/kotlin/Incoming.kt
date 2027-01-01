package app.duofiles.manager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.system.Os
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.compose.runtime.*
import app.duofiles.core.files.isBackupName
import java.io.File
import java.nio.file.Path
import java.util.UUID

/** ZIP, APK o .bak recibido de «Abrir con», pendiente de mostrarse. Solo se asigna desde la propia app. */
object Incoming {
    var file by mutableStateOf<Path?>(null)
}

private const val APK_TYPE = "application/vnd.android.package-archive"

class External(val name: String, val isZip: Boolean)

/** null si no es un ZIP, un APK ni una copia de seguridad: sigue el visor de siempre. */
fun external(c: Context, intent: Intent): External? {
    val uri = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW } ?: return null
    val shown = if (uri.scheme == "content") runCatching {
        c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() else null
    val name = (shown ?: uri.lastPathSegment)?.substringAfterLast('/')
        ?.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "archivo"
    if (isBackupName(name)) return External(name, false)
    if (name.endsWith(".apk", true) || intent.type == APK_TYPE) return External(name, false)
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

/** El original si se puede ubicar; si no, una copia temporal del ZIP o APK. */
fun locate(c: Context, uri: Uri, source: External): Path {
    realPath(c, uri, source.name)?.let { return it.toPath() }
    // Restaurar un .bak necesita su carpeta real: una copia no serviría.
    require(!isBackupName(source.name)) { "No se pudo ubicar la copia de seguridad. Abrila desde Dúo Files, en su carpeta." }
    val base = File(c.cacheDir, "external-zip")
    base.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.deleteRecursively() }
    val folder = File(base, UUID.randomUUID().toString()).apply { mkdirs() }
    // La extensión decide después cómo se muestra.
    val suffix = if (source.isZip) ".zip" else ".apk"
    val copy = File(folder, if (source.name.endsWith(suffix, true)) source.name else source.name + suffix)
    c.contentResolver.openInputStream(uri)!!.use { input -> copy.outputStream().use { input.copyTo(it) } }
    return copy.toPath()
}

/** Muestra lo recibido en el panel activo, igual que si se tocara dentro de la app. */
fun BrowserModel.showIncoming(file: Path) {
    closeSearch(); sharing = null; action = null; zipPrompt = null; apkPrompt = null
    val p = panels[active]
    val temporary = file.startsWith(getApplication<android.app.Application>().cacheDir.toPath())
    if (!temporary) {
        open(p, file.parent)
        p.scrollTo = file.name
    } else closeZip(p)
    p.selected = emptySet()
    if (isBackupName(file.name)) action = Action(Op.MENU, listOf(file), file.parent, panels[1 - active].dir)
    else if (file.ext == "apk") apkPrompt = file
    else openZip(p, file)
}

/** Va directo al instalador del sistema: así no vuelve a ofrecer Dúo Files. */
@Suppress("DEPRECATION")
private fun install(c: Context, apk: Path): Result<Unit> = runCatching {
    val uri = FileProvider.getUriForFile(c, "app.duofiles.manager.files", apk.toFile())
    c.startActivity(Intent(Intent.ACTION_INSTALL_PACKAGE).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

@Composable
fun ApkDialog(m: BrowserModel) {
    val apk = m.apkPrompt ?: return
    val context = LocalContext.current
    val close = { m.apkPrompt = null }
    AlertDialog(onDismissRequest = close, title = { Text("APK") }, text = { Text(apk.name) },
        dismissButton = { TextButton({ close(); m.openZip(m.panels[m.active], apk) }) { Text("Ver contenido") } },
        confirmButton = {
            TextButton({
                close()
                install(context, apk).onFailure { m.message = "No se pudo instalar: ${it.message}" }
            }) { Text("Instalar") }
        })
}
