@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.duofiles.manager

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import java.nio.file.Files
import java.nio.file.Path
import app.duofiles.core.files.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Results(val folders: List<Entry> = emptyList(), val groups: List<FolderGroup> = emptyList(), val count: Int = 0)

private enum class ViewMode(val label: String, val icon: Int) {
    LIST("Lista", R.drawable.ic_view_list), GRID("Cuadrícula", R.drawable.ic_view_grid), DETAIL("Detalles", R.drawable.ic_view_detail)
}

@Composable
private fun Choice(selected: Boolean, icon: Int, label: String, iconSize: Int, onClick: () -> Unit) =
    Row(Modifier.selectable(selected, onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null)
        Icon(painterResource(icon), label, Modifier.padding(start = 10.dp).size(iconSize.dp))
    }

/** Los archivos encontrados se muestran agrupados por la carpeta en la que están. */
@Composable
fun SearchScreen(m: BrowserModel) {
    val panel = m.panels[m.active]
    val context = LocalContext.current
    // La vista elegida se guarda y vale para todas las categorías.
    val prefs = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    var mode by remember { mutableStateOf(ViewMode.entries.firstOrNull { it.name == prefs.getString("view", null) } ?: ViewMode.GRID) }
    var large by remember { mutableStateOf(prefs.getBoolean("viewLarge", true)) }
    var choosing by remember { mutableStateOf(false) }
    val results by produceState(m.results, m.query, m.index, m.filter) {
        val query = m.query; val index = m.index; val type = m.filter
        value = withContext(Dispatchers.Default) {
            val found = index.filter { matchesSearch(it.path.name, it.isDirectory, query, type) }
            val (folders, files) = found.partition { it.isDirectory }
            Results(folders, groupByFolder(files), found.size)
        }
        m.results = value
    }
    val group = results.groups.firstOrNull { it.dir == m.openGroup }
    val selecting = m.picked.isNotEmpty()
    var more by remember { mutableStateOf(false) }
    // Estas funciones consultan el estado en el momento del toque, nunca una copia anterior.
    fun openedGroup() = m.results.groups.firstOrNull { it.dir == m.openGroup }
    fun all(): List<Path> = openedGroup()?.files?.map { it.path }
        ?: (m.results.folders.map { it.path } + m.results.groups.map { it.dir })
    // Seleccionar una carpeta de resultados abarca solo los archivos encontrados en ella, no lo demás.
    fun chosen(): List<Path> {
        val marked = m.picked
        return if (openedGroup() != null) all().filter { it in marked }
        else m.results.folders.map { it.path }.filter { it in marked } +
            m.results.groups.filter { it.dir in marked }.flatMap { g -> g.files.map { it.path } }
    }
    fun toggle(path: Path) { m.picked = if (path in m.picked) m.picked - path else m.picked + path }
    fun act(op: Op) {
        val items = chosen()
        if (items.isNotEmpty() && !m.busy) m.action = Action(op, items, items.first().parent, m.panels[1 - m.active].dir)
    }
    LaunchedEffect(m.openGroup, m.filter, m.query) { m.picked = emptySet() }
    // Tras borrar o mover se quitan de los resultados los que ya no existen.
    val seen = remember { m.operations }
    LaunchedEffect(m.operations) {
        if (m.operations != seen) {
            m.picked = emptySet()
            val old = m.index
            val gone = withContext(Dispatchers.IO) { old.filterNot { Files.exists(it.path) }.map { it.path }.toSet() }
            m.index = m.index.filterNot { it.path in gone }
        }
    }
    // Si una acción abre una carpeta, un ZIP o la pantalla de compartir, se sale del buscador.
    val startDir = remember { panel.dir }
    LaunchedEffect(panel.dir, panel.zip, m.sharing) {
        if (panel.dir != startDir || panel.zip != null || m.sharing != null) m.closeSearch()
    }
    BackHandler { if (m.picked.isNotEmpty()) m.picked = emptySet() else if (openedGroup() != null) m.openGroup = null else m.closeSearch() }

    fun reveal(e: Entry) {
        m.closeSearch(); m.open(panel, e.path.parent); panel.selected = setOf(e.path); m.action = null
    }
    fun menu(e: Entry) {
        m.action = Action(Op.MENU, listOf(e.path), e.path.parent, m.panels[1 - m.active].dir)
    }
    fun open(e: Entry) {
        if (e.isDirectory) { m.closeSearch(); m.open(panel, e.path) }
        else if (isBackupName(e.path.name)) menu(e)
        else if (kindOf(e.path) != null) {
            // Al deslizar se sigue el mismo orden de la cuadrícula (más recientes primero).
            m.viewingOrder = results.groups.firstOrNull { it.dir == e.path.parent }?.files?.map { it.path }
            m.viewing = e.path
        }
        else if (e.path.ext == "apk") openWith(context, e.path)
        else if (e.path.ext == "zip") { m.closeSearch(); m.open(panel, e.path.parent); m.openZip(panel, e.path) }
        else reveal(e)
    }

    /** Un resultado (o una carpeta con resultados) con la vista elegida. */
    @Composable
    fun cell(thumb: Entry, key: Path, name: String, click: () -> Unit, go: (() -> Unit)?) {
        val mark = if (m.picked.isNotEmpty()) key in m.picked else null
        val touch = Modifier.fillMaxWidth().combinedClickable(
            onClick = { if (m.picked.isNotEmpty()) toggle(key) else click() }, onLongClick = { toggle(key) })
        // Píxeles de la miniatura según el tamaño en pantalla.
        val side = if (mode == ViewMode.GRID && large) 540 else if (large || mode == ViewMode.GRID) 384 else 192
        if (mode == ViewMode.GRID) Column(touch, horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Thumbnail(thumb, Modifier.fillMaxWidth().aspectRatio(1f), side)
                if (mark != null) SelectCircle(mark)
            }
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall)
        } else Row(touch.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mark != null) SelectCircle(mark)
            Thumbnail(thumb, Modifier.size(if (large) 80.dp else 44.dp), side)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(name)
                if (go != null) Details(thumb)
                if (mode == ViewMode.DETAIL) Text("${thumb.path.parent}", style = MaterialTheme.typography.bodySmall)
            }
            if (go != null && m.picked.isEmpty()) TextButton(go) { Text("Ir") }
        }
    }
    @Composable
    fun result(e: Entry) = cell(e, e.path, e.path.name, { open(e) }, { reveal(e) })
    val columns = if (mode == ViewMode.GRID) GridCells.Adaptive(if (large) 160.dp else 104.dp) else GridCells.Fixed(1)

    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton({ m.closeSearch() }) { Text("←") }
            OutlinedTextField(m.query, { m.query = it; m.openGroup = null }, Modifier.weight(1f).then(autoKeyboard(m.focusSearch) { m.focusSearch = false }), singleLine = true,
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), "Buscar") },
                trailingIcon = { if (m.query.isNotEmpty()) TextButton({ m.query = "" }) { Text("✕") } })
            IconButton({ choosing = true }) { Icon(painterResource(R.drawable.ic_view_list), "Ver como") }
        }
        Row {
            TextButton({ m.search(panel.dir) }) { Text("En esta carpeta") }
            TextButton({ m.search(m.root) }) { Text("En todo el almacenamiento") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp)) {
            SearchFilter.entries.forEach { type ->
                FilterChip(m.filter == type, { m.filter = if (m.filter == type) null else type; m.openGroup = null },
                    { Text(type.label) })
            }
        }
        if (selecting) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ val every = all().toSet(); m.picked = if (m.picked.containsAll(every)) emptySet() else every }) { Text("Todo") }
            Text("Se seleccionó ${m.picked.size}", Modifier.weight(1f))
            TextButton({ m.picked = emptySet() }) { Text("Cancelar") }
        } else
        Text((if (m.indexing) "Buscando… " else "") + if (m.query.isEmpty() && m.filter == null) "${m.index.size} elementos" else "${results.count} resultados",
            Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium)
        if (m.busy) Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(Modifier.weight(1f).padding(16.dp))
            TextButton({ m.cancel() }) { Text("Cancelar") }
        }
        if (group != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ m.openGroup = null }) { Text("← Carpetas") }
                Text("${group.dir} (${group.files.size})", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            LazyVerticalGrid(columns, modifier = Modifier.weight(1f), state = m.groupScroll.getOrPut(group.dir) { LazyGridState() }, contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(group.files, key = { it.path.toString() }) { result(it) }
            }
        } else LazyVerticalGrid(columns, modifier = Modifier.weight(1f), state = m.gridState, contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results.folders, key = { "d" + it.path }) { result(it) }
            items(results.groups, key = { "g" + it.dir }) { g ->
                cell(g.files.first(), g.dir, "${g.dir.name} (${g.files.size})", { m.openGroup = g.dir }, null)
            }
        }
        if (selecting) Surface(Modifier.fillMaxWidth().padding(8.dp), RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (group != null) {
                    BarAction(R.drawable.ic_move, "Mover") { act(Op.MOVE) }
                    BarAction(R.drawable.ic_copy, "Copiar") { act(Op.COPY) }
                } else BarAction(R.drawable.ic_info, "Detalles") { act(Op.INFO) }
                BarAction(R.drawable.ic_share, "Compartir") {
                    val shareable = chosen().filter { !Files.isDirectory(it) }
                    if (shareable.isNotEmpty()) share(context, shareable)
                }
                BarAction(R.drawable.ic_delete, "Eliminar") { act(Op.DELETE) }
                Box {
                    BarAction(R.drawable.ic_more, "Más") { more = true }
                    DropdownMenu(more, { more = false }) {
                        val items = chosen()
                        val one = items.singleOrNull()
                        @Composable
                        fun option(label: String, run: () -> Unit) =
                            DropdownMenuItem(text = { Text(label) }, onClick = { more = false; run() })
                        option("Copiar al portapapeles") { copyToClipboard(context, chosen()) }
                        option("Detalles") { act(Op.INFO) }
                        if (one != null) option("Renombrar") { act(Op.RENAME) }
                        if (one != null && !Files.isDirectory(one)) option("Abrir con") { openWith(context, one) }
                        option("Comprimir") { act(Op.ZIP) }
                    }
                }
            }
        }
    }
    Actions(m)
    if (choosing) ModalBottomSheet({ choosing = false }) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text("Ver", color = MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                ViewMode.entries.forEach { v ->
                    Choice(mode == v, v.icon, v.label, 28) { mode = v; prefs.edit().putString("view", v.name).apply() }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                listOf(false, true).forEach { big ->
                    Choice(large == big, R.drawable.ic_view_image, if (big) "Grandes" else "Pequeñas", if (big) 36 else 24) {
                        large = big; prefs.edit().putBoolean("viewLarge", big).apply()
                    }
                }
            }
        }
    }
}
