package app.duofiles.manager

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.duofiles.core.files.*
import java.io.File
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Recibe ACTION_VIEW y ACTION_SEND. Trabaja sobre una copia; el original no se modifica. */
class OpenActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    private fun incoming(): Uri? =
        if (intent.action == Intent.ACTION_SEND) intent.getParcelableExtra(Intent.EXTRA_STREAM) else intent.data

    private fun import(uri: Uri): Path {
        require(uri.scheme == "content" || uri.scheme == "file") { "Origen no compatible" }
        var name = if (uri.scheme == "content") contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } else uri.lastPathSegment
        name = name?.substringAfterLast('/')?.takeUnless { it.isBlank() || it == "." || it == ".." } ?: "archivo"
        if (kindOf(File(name).toPath()) == null) {
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(intent.type ?: contentResolver.getType(uri) ?: "")
            if (extension != null && extension != "bin") name += ".$extension"
        }
        val folder = File(cacheDir, "incoming").apply { deleteRecursively(); mkdirs() }
        val file = File(folder, name)
        contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
        return file.toPath()
    }

    /** ZIP y .bak se abren en la app principal, donde se puede extraer y restaurar. */
    @Composable
    private fun HandOff(source: External) {
        var error by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) { runCatching { locate(this@OpenActivity, intent.data!!, source) } }
                .onSuccess {
                    Incoming.file = it
                    startActivity(Intent(this@OpenActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    finish()
                }.onFailure { error = it.message }
        }
        Text(error?.let { "No se pudo abrir: $it" } ?: "Abriendo…", Modifier.padding(24.dp))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).toPath()
        val source = external(this, intent)
        setContent {
            DuoTheme(isSystemInDarkTheme()) {
                if (source != null) {
                    HandOff(source)
                    return@DuoTheme
                }
                val result by produceState<Result<Path>?>(null) {
                    value = withContext(Dispatchers.IO) { runCatching { import(incoming()!!) } }
                }
                val path = result?.getOrNull()
                when {
                    result == null -> Text("Abriendo…", Modifier.padding(24.dp))
                    path == null -> Text("No se pudo abrir: ${result?.exceptionOrNull()?.message}", Modifier.padding(24.dp))
                    else -> Column(Modifier.fillMaxSize()) {
                        if (kindOf(path) != Kind.TEXT) TextButton({
                            val saved = runCatching { FileOps().copy(path, downloads, Conflict.KEEP_BOTH) }
                            Toast.makeText(this@OpenActivity, if (saved.isSuccess) "Copia guardada en Descargas"
                                else "No se pudo guardar. Abrí Dúo Files y concedé el acceso.", Toast.LENGTH_LONG).show()
                        }) { Text("Guardar copia en Descargas") }
                        Viewer(path, isSystemInDarkTheme(), downloads, immersive = false) { finish() }
                    }
                }
            }
        }
    }
}
