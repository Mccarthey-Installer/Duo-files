package app.duofiles.manager

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.duofiles.core.files.Entry
import java.nio.file.Files
import java.nio.file.Path

/** Lista TODOS los archivos que se van a enviar, uno por fila. */
@Composable
fun ShareScreen(m: BrowserModel, files: List<Path>) {
    val context = LocalContext.current
    BackHandler { m.sharing = null }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ m.sharing = null }) { Text("← Volver") }
            Text("${files.size} archivos para compartir", style = MaterialTheme.typography.titleMedium)
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(files, key = { _, path -> path.toString() }) { i, path ->
                val entry = remember(path) {
                    val file = path.toFile()
                    Entry(path, false, file.length(), file.lastModified())
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Thumbnail(entry)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text("${i + 1}. ${path.name}")
                        Text("$path", style = MaterialTheme.typography.bodySmall)
                        if (Files.exists(path)) Details(entry)
                        else Text("Ya no existe", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        Button({
            if (share(context, files)) { m.panels[m.active].selected = emptySet(); m.sharing = null }
        }, Modifier.fillMaxWidth().padding(12.dp)) { Text("Compartir ${files.size} archivos") }
    }
}
