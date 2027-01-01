package app.duofiles.manager

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.duofiles.core.files.Entry
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Elegir destino recorriendo el teléfono; empieza donde está guardado el original. */
@Composable
fun FolderPicker(m: BrowserModel, start: Path, label: String, canPick: (Path) -> Boolean, close: () -> Unit, pick: (Path) -> Unit) {
    var dir by remember { mutableStateOf(if (start.startsWith(m.root) && Files.isDirectory(start)) start else m.root) }
    val listed by produceState<Pair<Path, List<Entry>>?>(null, dir) {
        value = dir to withContext(Dispatchers.IO) { runCatching { m.ops.list(dir) }.getOrDefault(emptyList()) }
    }
    val colors = MaterialTheme.colorScheme
    // «Atrás» sube una carpeta; en la principal cierra.
    Dialog({ if (dir == m.root) close() else { dir = dir.parent } },
        DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        // No ocupa toda la pantalla: así los botones nunca quedan bajo la barra del teléfono.
        Surface(Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.85f), RoundedCornerShape(28.dp)) {
            Column {
                val crumbs = generateSequence(dir) { if (it == m.root) null else it.parent }.toList().reversed()
                val path = rememberScrollState()
                LaunchedEffect(dir, path.maxValue) { path.scrollTo(path.maxValue) }
                Row(Modifier.fillMaxWidth().horizontalScroll(path).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    crumbs.forEachIndexed { i, folder ->
                        if (i > 0) Text("›")
                        TextButton({ dir = folder }) {
                            Text(if (folder == m.root) "Almacenamiento interno" else folder.name,
                                color = if (folder == dir) colors.primary else colors.onSurfaceVariant)
                        }
                    }
                }
                val entries = listed?.takeIf { it.first == dir }?.second
                if (entries == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                key(dir) {
                    LazyColumn(Modifier.weight(1f)) {
                        items(entries.orEmpty(), key = { it.path.toString() }) { e ->
                            // Los archivos se ven para ubicarse, pero solo se entra a carpetas.
                            val touch = if (e.isDirectory) Modifier.clickable { dir = e.path } else Modifier.alpha(0.6f)
                            Row(Modifier.fillMaxWidth().then(touch).padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Thumbnail(e)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(e.path.name)
                                    Details(e)
                                }
                            }
                            HorizontalDivider(Modifier.padding(start = 68.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceEvenly) {
                    TextButton(close) { Text("Cancelar", style = MaterialTheme.typography.titleMedium) }
                    TextButton({ pick(dir) }, enabled = canPick(dir)) { Text(label, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}
