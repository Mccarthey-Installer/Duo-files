@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.duofiles.manager

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.duofiles.core.files.*
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun mimeOf(path: Path) =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(path.ext) ?: "application/octet-stream"

/** «Abrir desde»: otra app pide uno o varios archivos y Dúo Files se los entrega, solo para leer. */
class PickActivity : ComponentActivity() {
    private var granted by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        granted = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
            else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        val wanted = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOfNotNull(intent.type)
        val many = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        setContent {
            DuoTheme(prefs.getBoolean("dark", isSystemInDarkTheme())) {
                if (granted) Picker(wanted, many, prefs.getBoolean("hideHidden", true), ::deliver) { finish() }
                else Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text("Abrí Dúo Files una vez y concedé el acceso al almacenamiento; después volvé a elegir el archivo.")
                    Spacer(Modifier.height(24.dp))
                    Button({ finish() }) { Text("Cerrar") }
                }
            }
        }
    }

    private fun deliver(files: List<Path>) {
        runCatching {
            val uris = files.map { FileProvider.getUriForFile(this, "app.duofiles.manager.files", it.toFile()) }
            val result = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (uris.size == 1) result.data = uris[0]
            // Con varios, Android los lee (y les da permiso) desde clipData.
            val clip = ClipData.newUri(contentResolver, files[0].fileName.toString(), uris[0])
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            result.clipData = clip
            setResult(Activity.RESULT_OK, result)
            finish()
        }.onFailure { Toast.makeText(this, "No se pudo entregar: ${it.message}", Toast.LENGTH_LONG).show() }
    }
}

@Composable
private fun Picker(wanted: List<String>, many: Boolean, hide: Boolean, deliver: (List<Path>) -> Unit, cancel: () -> Unit) {
    val root = remember { Environment.getExternalStorageDirectory().toPath() }
    var dir by remember { mutableStateOf(root) }
    var picked by remember { mutableStateOf(setOf<Path>()) }
    var query by remember { mutableStateOf("") }
    val listed by produceState<Pair<Path, List<Entry>>?>(null, dir) {
        value = dir to withContext(Dispatchers.IO) {
            runCatching {
                FileOps().list(dir)
                    .filter { !hide || !isHidden(it.path, dir) }
                    .filter { it.isDirectory || acceptsMime(mimeOf(it.path), wanted) }
                    // Carpetas por nombre; archivos del más nuevo al más viejo, que es lo que casi siempre se busca.
                    .sortedWith(compareByDescending<Entry> { it.isDirectory }
                        .thenBy { if (it.isDirectory) it.path.fileName.toString().lowercase() else "" }
                        .thenByDescending { it.modified })
            }.getOrDefault(emptyList())
        }
    }
    fun enter(next: Path) { dir = next; query = "" }
    fun toggle(path: Path) { picked = picked.toggle(path) }
    BackHandler {
        if (picked.isNotEmpty()) picked = emptySet() else if (dir != root) enter(dir.parent) else cancel()
    }
    val loaded = listed?.takeIf { it.first == dir }?.second
    val shown = loaded.orEmpty().filter { it.path.fileName.toString().contains(query, true) }
    val grid = remember(dir) { LazyGridState() }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ if (dir == root) cancel() else enter(dir.parent) }) { Text("←") }
            Text(if (dir == root) "Almacenamiento interno" else dir.fileName.toString(), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, maxLines = 1)
            TextButton(cancel) { Text("Cancelar") }
        }
        SearchField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), placeholder = "Buscar en esta carpeta")
        if (loaded != null && shown.isEmpty()) Text("No hay archivos para elegir aquí", Modifier.padding(16.dp))
        Row(Modifier.weight(1f)) {
            LazyVerticalGrid(GridCells.Fixed(1), Modifier.weight(1f).fillMaxHeight(), grid) {
                items(shown, key = { it.path.toString() }) { e ->
                    Row(Modifier.fillMaxWidth().combinedClickable(
                        onClick = {
                            if (e.isDirectory) enter(e.path)
                            else if (picked.isNotEmpty()) toggle(e.path)
                            else deliver(listOf(e.path))
                        },
                        onLongClick = { if (many && !e.isDirectory) toggle(e.path) })
                        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (picked.isNotEmpty() && !e.isDirectory) SelectCircle(e.path in picked)
                        Thumbnail(e)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(e.path.fileName.toString())
                            Details(e)
                        }
                    }
                }
            }
            FastScrollbar(grid)
        }
        if (picked.isNotEmpty())
            Button({ deliver(picked.toList()) }, Modifier.fillMaxWidth().padding(12.dp)) { Text("Elegir (${picked.size})") }
        else if (many) Text("Mantené presionado un archivo para elegir varios",
            Modifier.padding(12.dp), style = MaterialTheme.typography.labelMedium)
    }
}
