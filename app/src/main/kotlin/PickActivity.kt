package app.duofiles.manager

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.duofiles.core.files.*
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Otra app pide un archivo (ACTION_GET_CONTENT): se elige entre los recientes. */
class PickActivity : ComponentActivity() {
    private var granted by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        granted = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    private fun typeOf(path: Path) =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(path.ext) ?: "application/octet-stream"

    private fun deliver(files: List<Path>) {
        try {
            if (files.any { !Files.isRegularFile(it) }) throw IllegalStateException("Un archivo ya no existe")
            val uris = files.map { FileProvider.getUriForFile(this, "app.duofiles.manager.files", it.toFile()) }
            val result = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // Con varios van todos juntos en clipData: así ninguna app toma solo el primero.
            if (uris.size == 1) result.data = uris[0]
            else result.clipData = ClipData(
                ClipDescription("Archivos", files.map { typeOf(it) }.distinct().toTypedArray()), ClipData.Item(uris[0])
            ).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            setResult(RESULT_OK, result)
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo adjuntar: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val many = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        val accepted = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()?.takeIf { it.isNotEmpty() }
            ?: listOf(intent.type ?: "*/*")
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        setContent {
            DuoTheme(prefs.getBoolean("dark", isSystemInDarkTheme())) {
                var recent by remember { mutableStateOf<List<Entry>?>(null) }
                var marked by remember { mutableStateOf(listOf<String>()) }
                var query by remember { mutableStateOf("") }
                LaunchedEffect(granted) {
                    if (!granted) return@LaunchedEffect
                    val root = Environment.getExternalStorageDirectory().toPath()
                    val log = withContext(Dispatchers.IO) { runCatching { downloadLog(applicationContext, root, true) }.getOrNull() }
                    fun usable() = log?.downloads().orEmpty().asEntries().filter { mimeAccepted(typeOf(it.path), accepted) }
                    // Primero lo guardado; después lo descargado desde la última vez.
                    recent = withContext(Dispatchers.IO) { usable().filter { Files.exists(it.path) } }.takeIf { it.isNotEmpty() }
                    recent = withContext(Dispatchers.IO) {
                        runCatching { log?.scan(mediaDates(applicationContext), ::systemChange) }
                        usable().filter { Files.exists(it.path) }
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ finish() }) { Text("✕") }
                        Text("Reciente", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        if (marked.isNotEmpty()) TextButton({ marked = emptyList() }) { Text("Quitar selección") }
                    }
                    if (!granted) Column(Modifier.padding(24.dp)) {
                        Text("Para elegir archivos, Dúo Files necesita acceso al almacenamiento.")
                        Button({ startActivity(Intent(this@PickActivity, MainActivity::class.java)) }) { Text("Conceder acceso") }
                    } else {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            singleLine = true, placeholder = { Text("Buscar en recientes") })
                        val shown = recent?.filter { query.isEmpty() || matchesPrefix(it.path.name, query) }
                        if (shown == null) Text("Buscando…", Modifier.padding(16.dp))
                        else if (shown.isEmpty()) Text("No hay archivos recientes que esta app admita.", Modifier.padding(16.dp))
                        LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            items(shown.orEmpty(), key = { it.path.toString() }) { entry ->
                                val key = entry.path.toString()
                                fun choose() {
                                    if (!many) deliver(listOf(entry.path))
                                    else marked = if (key in marked) marked.filter { it != key } else marked + key
                                }
                                Row(Modifier.fillMaxWidth().clickable { choose() }.padding(top = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    if (many) Checkbox(key in marked, { choose() })
                                    RecentIcon(entry, 48.dp, 192)
                                    RecentText(entry, false, Modifier.weight(1f))
                                }
                            }
                        }
                        if (many) Button({ deliver(marked.map { java.nio.file.Paths.get(it) }) },
                            Modifier.fillMaxWidth().padding(12.dp), enabled = marked.isNotEmpty()) {
                            Text(if (marked.isEmpty()) "Elegí uno o varios" else "Adjuntar (${marked.size})")
                        }
                    }
                }
            }
        }
    }
}
