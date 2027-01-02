@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.duofiles.manager

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import app.duofiles.core.files.*
import java.io.File
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Un ZIP abierto en un panel. La clave vive solo aquí y se pierde al salir. */
class ZipView(val file: Path, val password: String, val items: List<ZipItem>,
    /** ZIP que contiene a este, si se abrió desde dentro de otro. */
    val parent: ZipView? = null) {
    var inner by mutableStateOf("")
    var selected by mutableStateOf(setOf<String>())
    val scroll = HashMap<String, LazyListState>()
    /** Archivo que se está abriendo. */
    var opening: Job? = null
}

/** Origen de un archivo temporal extraído de un ZIP para poder guardar de vuelta. */
data class ZipEditOrigin(val zipFile: Path, val entryPath: String, val password: String)

class ZipPrompt(val panel: Panel, val file: Path, val parent: ZipView? = null)

private fun BrowserModel.enter(p: Panel, file: Path, password: String, parent: ZipView?) {
    val from = p.dir
    viewModelScope.launch {
        withContext(Dispatchers.IO) { runCatching { listZip(file) } }
            .onSuccess {
                if (p.dir == from && (parent == null || p.zip === parent)) {
                    p.selected = emptySet(); p.arrived = emptySet(); p.zip = ZipView(file, password, it, parent)
                }
            }
            .onFailure { message = "No se pudo abrir el ZIP: ${it.message}" }
    }
}

/** Entra directamente; solo pide clave si el ZIP está cifrado. */
fun BrowserModel.openZip(p: Panel, file: Path, parent: ZipView? = null) {
    viewModelScope.launch {
        withContext(Dispatchers.IO) { runCatching { zipEncrypted(file) } }
            .onSuccess { if (it) zipPrompt = ZipPrompt(p, file, parent) else enter(p, file, "", parent) }
            .onFailure { message = "No se pudo abrir el ZIP: ${it.message}" }
    }
}

fun BrowserModel.closeZip(p: Panel) {
    if (p.zip == null) return
    p.zip = null
    // Las copias temporales pueden venir de un ZIP cifrado: no se dejan en el teléfono.
    if (panels.none { it.zip != null }) {
        zipOrigins.clear()
        zipCache.deleteRecursively()
    }
}

fun BrowserModel.zipUp(p: Panel) {
    val zip = p.zip ?: return
    zip.selected = emptySet()
    if (zip.inner.isEmpty()) { if (zip.parent != null) p.zip = zip.parent else closeZip(p) } else zip.inner = zip.inner.substringBeforeLast('/', "")
}

@Composable
fun ZipPasswordDialog(m: BrowserModel) {
    val prompt = m.zipPrompt ?: return
    var password by remember(prompt) { mutableStateOf("") }
    var wrong by remember(prompt) { mutableStateOf(false) }
    var checking by remember(prompt) { mutableStateOf(false) }
    val close = { m.zipPrompt = null }
    AlertDialog(onDismissRequest = close, title = { Text("ZIP con contraseña") },
        text = {
            Column {
                PasswordField(password, { password = it; wrong = false }, "Contraseña", isError = wrong)
                if (wrong) Text("Contraseña incorrecta", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(close) { Text("Cancelar") } },
        confirmButton = {
            TextButton({
                checking = true
                val key = password
                m.viewModelScope.launch {
                    val ok = withContext(Dispatchers.IO) { runCatching { zipPasswordWorks(prompt.file, key) }.getOrDefault(false) }
                    checking = false
                    if (m.zipPrompt !== prompt) return@launch
                    if (ok) { close(); m.enter(prompt.panel, prompt.file, key, prompt.parent) } else wrong = true
                }
            }, enabled = password.isNotEmpty() && !checking) { Text("Entrar") }
        })
}

// Abrir no es una operación: sin barra de progreso ni escaneo de descargas.
fun BrowserModel.viewZipItem(context: Context, panel: Panel, zip: ZipView, item: ZipItem) {
    // Solo se abre lo último que se tocó.
    zip.opening?.cancel()
    zip.opening = viewModelScope.launch {
        val job = coroutineContext[Job]!!
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val folder = File(zipCache, UUID.randomUUID().toString()).apply { mkdirs() }
                extractItem(zip.file, item, folder.toPath(), zip.password) { !job.isActive }
            }
        }
        // Si mientras tanto se salió de esa carpeta o se abrió otra cosa, no se interrumpe.
        if (panel.zip !== zip || zip.inner != item.parent || viewing != null || searching) return@launch
        result.onSuccess { file ->
            if (!item.isDirectory) {
                zipOrigins[file] = ZipEditOrigin(zip.file, item.path, zip.password)
            }
            openFile(context, file) { openZip(panel, file, zip) }
        }.onFailure { message = it.message ?: it.toString() }
    }
}

/** Contenido del ZIP: tocar abre; mantener presionado marca. */
@Composable
fun ZipPanel(m: BrowserModel, panel: Panel, zip: ZipView, active: Boolean, modifier: Modifier, activate: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val children = remember(zip, zip.inner) { zipChildren(zip.items, zip.inner) }
    var everything by remember(zip) { mutableStateOf(false) }

    val folders = children.count { it.isDirectory }
    val files = children.size - folders
    Column(modifier.fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().background(if (active) colors.primaryContainer else colors.surfaceVariant)) {
            Text("‹", Modifier.clickable { activate(); m.zipUp(panel) }.padding(12.dp), style = MaterialTheme.typography.titleLarge)
            Text("🗜 ${zip.file.name}/${zip.inner}", Modifier.weight(1f).clickable { activate(); m.zipUp(panel) }.padding(8.dp),
                style = MaterialTheme.typography.labelMedium)
        }
        val summary = buildString {
            if (folders > 0) append("$folders carpeta${if (folders == 1) "" else "s"}")
            if (folders > 0 && files > 0) append(" · ")
            if (files > 0) append("$files archivo${if (files == 1) "" else "s"}")
            if (isEmpty()) append("Vacío")
        }
        Text(summary, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        TextButton({ activate(); if (m.free()) everything = true }) { Text(if (m.single) "Extraer todo…" else "Extraer todo al otro panel") }
        LazyColumn(state = zip.scroll.getOrPut(zip.inner) { LazyListState() }) {
            items(children, key = { it.path }) { item ->
                val picked = item.path in zip.selected
                Row(Modifier.fillMaxWidth().background(if (picked) colors.secondaryContainer else colors.surface).combinedClickable(
                    onClick = {
                        activate()
                        if (zip.selected.isNotEmpty()) zip.selected = if (picked) zip.selected.minus(item.path) else zip.selected.plus(item.path)
                        else if (item.isDirectory) zip.inner = item.path else m.viewZipItem(context, panel, zip, item)
                    },
                    onLongClick = { activate(); zip.selected = zip.selected.plus(item.path) },
                ).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Entrada solo para elegir el icono: el archivo no existe en disco.
                    val symbol = icon(Entry(zip.file.resolve(item.name), item.isDirectory, item.size, item.modified))
                    Box(Modifier.size(44.dp), Alignment.Center) {
                        if (!item.isDirectory && usesDocIcon(item.name))
                            Image(painterResource(R.drawable.ic_doc), "Documento", Modifier.size(40.dp))
                        else Text(symbol, style = MaterialTheme.typography.headlineMedium)
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(item.name, maxLines = 3, style = MaterialTheme.typography.bodyMedium)
                        Text(detailLine(item.modified, item.size), style = MaterialTheme.typography.labelSmall)
                    }
                    if (m.single && zip.selected.isNotEmpty()) SelectCircle(picked)
                }
            }
        }
    }
    if (everything) {
        val close = { everything = false }
        fun extractTo(to: Path, show: (Path) -> Unit) {
            var out: Path? = null
            m.run(after = { out?.let(show) }, outputs = { listOfNotNull(out) }, work = { zipBytes(zip.file) }) {
                out = extract(zip.file, to, zip.password) { m.cancelled() }
            }
        }
        if (m.single) FolderPicker(m, panel.dir, "Extraer aquí", { true }, close) { to ->
            close()
            extractTo(to) { m.reveal(it.parent, listOf(it.name)) }
        }
        // Con dos paneles va directo a la carpeta del otro.
        else LaunchedEffect(Unit) {
            close()
            val receiver = m.panels[1 - m.panels.indexOf(panel)]
            m.otherPanelFolder()?.let { to -> extractTo(to) { m.showArrived(receiver, it.parent, listOf(it.name)) } }
        }
    }
}
