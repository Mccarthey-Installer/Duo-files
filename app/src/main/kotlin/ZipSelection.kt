package app.duofiles.manager

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import app.duofiles.core.files.*
import java.io.File
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Solo se modifica un .zip real: en uno anidado, temporal o APK el cambio se perdería o lo dañaría. */
private fun BrowserModel.canChange(zip: ZipView): Boolean {
    val ok = zip.parent == null && zip.file.fileName.toString().endsWith(".zip", true) &&
        !zip.file.startsWith(getApplication<android.app.Application>().cacheDir.toPath())
    if (!ok) message = "De aquí solo se puede copiar: este archivo comprimido no se puede modificar."
    return ok
}

/** Vuelve a leer el ZIP en los paneles que lo muestran, sin cambiar de carpeta. */
private fun BrowserModel.reloadZip(file: Path) = panels.forEach { p ->
    val old = p.zip?.takeIf { it.file == file && it.parent == null } ?: return@forEach
    viewModelScope.launch {
        withContext(Dispatchers.IO) { runCatching { listZip(file) } }.onSuccess { items ->
            if (p.zip !== old) return@onSuccess
            var inner = old.inner
            while (inner.isNotEmpty() && items.none { it.isDirectory && it.path == inner }) inner = inner.substringBeforeLast('/', "")
            p.zip = ZipView(file, old.password, items).also { it.inner = inner; it.scroll.putAll(old.scroll) }
        }.onFailure { closeZip(p) }
    }
}

/** Copia lo marcado a [to]; con [move] además lo quita del ZIP, solo si todo se extrajo bien. */
private fun BrowserModel.take(zip: ZipView, items: List<ZipItem>, to: Path, move: Boolean, show: (List<String>) -> Unit) {
    val out = ArrayList<Path>()
    var removed = false
    run(after = { show(out.map { it.fileName.toString() }); if (removed) reloadZip(zip.file) }, outputs = { out }, work = {
        items.sumOf { zipBytes(zip.file, it.path) } + if (move) removeWork(zip.file, items.map { it.path }) else 0L
    }) {
        items.forEach { out.add(extractItem(zip.file, it, to, zip.password) { cancelled() }) }
        if (move) { removeZipEntries(zip.file, items.map { it.path }); removed = true }
    }
}

private fun BrowserModel.remove(zip: ZipView, items: List<ZipItem>) =
    run(after = { reloadZip(zip.file) }, work = { removeWork(zip.file, items.map { it.path }) }) { removeZipEntries(zip.file, items.map { it.path }) }

/** La misma franja de los paneles, para lo marcado dentro de un ZIP. */
@Composable
fun ZipSelectionBar(m: BrowserModel, panel: Panel, zip: ZipView) {
    val context = LocalContext.current
    val children = remember(zip, zip.inner) { zipChildren(zip.items, zip.inner) }
    val items = children.filter { it.path in zip.selected }
    var more by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    // No null mientras se elige la carpeta; true si es para mover.
    var picking by remember { mutableStateOf<Boolean?>(null) }

    fun send(move: Boolean) {
        if (!m.free() || (move && !m.canChange(zip))) return
        if (m.single) { picking = move; return }
        val receiver = m.panels[1 - m.panels.indexOf(panel)]
        val to = m.otherPanelFolder() ?: return
        zip.selected = emptySet()
        m.take(zip, items, to, move) { m.showArrived(receiver, to, it) }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ zip.selected = emptySet() }) { Text("✕ ${items.size}") }
        TextButton({ zip.selected = children.map { it.path }.toSet() }) { Text("Seleccionar todo") }
    }
    Franja(move = { send(true) }, copy = { send(false) },
        share = {
            if (items.any { it.isDirectory }) m.message = "Las carpetas no se pueden compartir. Extraelas primero."
            else m.viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    runCatching {
                        items.map {
                            val folder = File(m.zipCache, UUID.randomUUID().toString()).apply { mkdirs() }
                            extractItem(zip.file, it, folder.toPath(), zip.password)
                        }
                    }
                }.onSuccess { share(context, it); zip.selected = emptySet() }
                    .onFailure { m.message = it.message ?: it.toString() }
            }
        },
        delete = { if (m.free() && m.canChange(zip)) deleting = true },
        open = more, setOpen = { more = it }) {
        items.singleOrNull()?.let { one ->
            DropdownMenuItem(text = { Text("Abrir") }, onClick = {
                more = false; zip.selected = emptySet()
                if (one.isDirectory) zip.inner = one.path else m.viewZipItem(context, panel, zip, one)
            })
        }
        DropdownMenuItem(text = { Text(if (m.single) "Extraer…" else "Extraer al otro panel") },
            onClick = { more = false; send(false) })
    }

    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Eliminar del ZIP") },
        text = { Text("Se quitarán ${items.size} elementos. El ZIP anterior se conserva como copia .bak.") },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancelar") } },
        confirmButton = { TextButton({ deleting = false; zip.selected = emptySet(); m.remove(zip, items) }) { Text("Eliminar") } })
    picking?.let { move ->
        FolderPicker(m, panel.dir, if (move) "Mover aquí" else "Copiar aquí", { true }, { picking = null }) { to ->
            picking = null; zip.selected = emptySet()
            m.take(zip, items, to, move) { m.reveal(to, it) }
        }
    }
}
