@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.duofiles.manager

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.duofiles.core.files.*
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*

class Panel(start: Path) {
    var dir by mutableStateOf(start)
    var entries by mutableStateOf(listOf<Entry>())
    var selected by mutableStateOf(setOf<Path>())
    val scroll = LazyListState()
}

class BrowserModel(app: Application) : AndroidViewModel(app) {
    val root: Path = Environment.getExternalStorageDirectory().toPath()
    val panels = listOf(Panel(root), Panel(root))
    var active by mutableStateOf(0)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var editing by mutableStateOf<Path?>(null)
    private val cancel = AtomicBoolean()
    val ops = FileOps(cancelled = { cancel.get() })

    init { refresh() }

    fun open(p: Panel, dir: Path) { p.dir = dir; p.selected = emptySet(); p.entries = emptyList(); refresh() }

    fun refresh() = panels.forEach { p ->
        viewModelScope.launch {
            val dir = p.dir
            val result = withContext(Dispatchers.IO) { runCatching { ops.list(dir) } }
            if (dir != p.dir) return@launch
            p.entries = result.getOrDefault(emptyList())
            p.selected = p.selected.filter { s -> p.entries.any { it.path == s } }.toSet()
            result.onFailure { message = "No se puede leer la carpeta: ${it.message}" }
        }
    }

    fun run(block: () -> Unit) {
        if (busy) return
        busy = true; cancel.set(false)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching(block) }.onFailure { message = it.message ?: it.toString() }
            busy = false; refresh()
        }
    }
    fun cancel() = cancel.set(true)
}

private fun openFile(context: Context, path: Path) {
    val file = path.toFile()
    val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
    try {
        val uri = FileProvider.getUriForFile(context, "app.duofiles.manager.files", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: Exception) { Toast.makeText(context, "No se pudo abrir el archivo", Toast.LENGTH_SHORT).show() }
}

private val textTypes = setOf("txt", "sh", "json", "conf", "xml", "yaml", "yml", "log", "md", "ini", "cfg", "properties")

@Composable
fun Browser(dark: Boolean, toggleTheme: () -> Unit) {
    val m: BrowserModel = viewModel()
    val context = LocalContext.current
    var single by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf<Boolean?>(null) } // true = mover
    val editing = m.editing
    if (editing != null) { Editor(editing, dark) { m.editing = null; m.refresh() }; return }

    val p = m.panels[m.active]
    val other = m.panels[1 - m.active]
    BackHandler(p.selected.isNotEmpty() || p.dir != m.root) {
        if (p.selected.isNotEmpty()) p.selected = emptySet() else m.open(p, p.dir.parent)
    }

    fun start(move: Boolean, conflict: Conflict) {
        val items = p.selected.toList(); val dest = other.dir
        p.selected = emptySet()
        m.run { items.forEach { if (move) m.ops.move(it, dest, conflict) else m.ops.copy(it, dest, conflict) } }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ val a = m.panels[0].dir; m.open(m.panels[0], m.panels[1].dir); m.open(m.panels[1], a) }) { Text("⇄ Intercambiar") }
            TextButton({ single = !single }) { Text(if (single) "Doble panel" else "Un panel") }
            TextButton({ m.active = 1 - m.active }) { Text("Panel ${m.active + 1}") }
            TextButton({ m.refresh() }) { Text("Actualizar") }
            TextButton(toggleTheme) { Text("Tema") }
        }
        if (m.busy) Row {
            LinearProgressIndicator(Modifier.weight(1f).padding(16.dp))
            TextButton({ m.cancel() }) { Text("Cancelar") }
        }
        Row(Modifier.weight(1f)) {
            m.panels.forEachIndexed { i, panel ->
                if (!single || i == m.active) PanelView(panel, i == m.active, Modifier.weight(1f),
                    up = { m.active = i; if (panel.dir != m.root) m.open(panel, panel.dir.parent) },
                    tap = { e ->
                        m.active = i
                        if (panel.selected.isNotEmpty()) panel.selected = panel.selected.toggle(e.path)
                        else if (e.isDirectory) m.open(panel, e.path)
                        else if (e.path.toFile().extension.lowercase() in textTypes) m.editing = e.path
                        else openFile(context, e.path)
                    },
                    hold = { e -> m.active = i; panel.selected = panel.selected.toggle(e.path) })
            }
        }
        val some = p.selected.isNotEmpty() && !m.busy
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ transfer = false }, enabled = some) { Text("Copiar") }
            TextButton({ transfer = true }, enabled = some) { Text("Mover") }
            TextButton({ naming = p.selected.first().fileName.toString() }, enabled = some && p.selected.size == 1) { Text("Renombrar") }
            TextButton({ deleting = true }, enabled = some) { Text("Eliminar") }
            TextButton({ naming = "" }, enabled = !m.busy) { Text("Nueva carpeta") }
            TextButton({ p.selected = p.entries.map { it.path }.toSet() }) { Text("Todo") }
        }
    }

    transfer?.let { move ->
        AlertDialog(onDismissRequest = { transfer = null },
            title = { Text(if (move) "Mover al otro panel" else "Copiar al otro panel") },
            text = { Text("Destino: ${other.dir}\nSi ya existe un nombre:") },
            confirmButton = { Column {
                listOf("Conservar ambos" to Conflict.KEEP_BOTH, "Omitir" to Conflict.SKIP, "Reemplazar" to Conflict.REPLACE)
                    .forEach { (label, c) -> TextButton({ transfer = null; start(move, c) }) { Text(label) } }
                TextButton({ transfer = null }) { Text("Cancelar") }
            } })
    }
    if (deleting) Confirm("¿Eliminar ${p.selected.size} elemento(s)? No se puede deshacer.", { deleting = false }) {
        val items = p.selected.toList(); p.selected = emptySet()
        m.run { items.forEach { m.ops.delete(it) } }
    }
    naming?.let { initial ->
        var name by remember { mutableStateOf(initial) }
        AlertDialog(onDismissRequest = { naming = null },
            title = { Text(if (initial.isEmpty()) "Nueva carpeta" else "Renombrar") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            dismissButton = { TextButton({ naming = null }) { Text("Cancelar") } },
            confirmButton = { TextButton({
                naming = null
                val target = p.selected.firstOrNull(); val dir = p.dir; p.selected = emptySet()
                m.run { if (initial.isEmpty()) m.ops.createDir(dir, name) else m.ops.rename(target!!, name) }
            }) { Text("Aceptar") } })
    }
    m.message?.let { AlertDialog(onDismissRequest = { m.message = null }, text = { Text(it) },
        confirmButton = { TextButton({ m.message = null }) { Text("Cerrar") } }) }
}

private fun Set<Path>.toggle(p: Path) = if (p in this) this - p else this + p

@Composable
fun Confirm(text: String, close: () -> Unit, yes: () -> Unit) = AlertDialog(
    onDismissRequest = close, text = { Text(text) },
    dismissButton = { TextButton(close) { Text("Cancelar") } },
    confirmButton = { TextButton({ yes(); close() }) { Text("Aceptar") } })

@Composable
private fun PanelView(panel: Panel, active: Boolean, modifier: Modifier, up: () -> Unit, tap: (Entry) -> Unit, hold: (Entry) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxHeight().padding(2.dp).border(if (active) 2.dp else 1.dp, if (active) colors.primary else colors.outlineVariant)) {
        Text("↑ ${panel.dir}", Modifier.fillMaxWidth().clickable(onClick = up).padding(8.dp),
            style = MaterialTheme.typography.labelMedium)
        HorizontalDivider()
        LazyColumn(state = panel.scroll) {
            items(panel.entries) { e ->
                Column(Modifier.fillMaxWidth()
                    .background(if (e.path in panel.selected) colors.primaryContainer else colors.surface)
                    .combinedClickable(onClick = { tap(e) }, onLongClick = { hold(e) }).padding(8.dp)) {
                    Text("${if (e.isDirectory) "📁" else "📄"} ${e.path.fileName}", maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                    if (!e.isDirectory) Text("${(e.size + 1023) / 1024} KB", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
