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
    BackHandler { if (group != null) m.openGroup = null else m.closeSearch() }

    fun reveal(e: Entry) {
        m.closeSearch(); m.open(panel, e.path.parent); panel.selected = setOf(e.path); m.action = null
    }
    fun menu(e: Entry) {
        reveal(e); m.action = Action(Op.MENU, listOf(e.path), e.path.parent, m.panels[1 - m.active].dir)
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
    fun cell(thumb: Entry, name: String, click: () -> Unit, hold: (() -> Unit)?, go: (() -> Unit)?) {
        val touch = Modifier.fillMaxWidth().combinedClickable(onClick = click, onLongClick = hold)
        // Píxeles de la miniatura según el tamaño en pantalla.
        val side = if (mode == ViewMode.GRID && large) 540 else if (large || mode == ViewMode.GRID) 384 else 192
        if (mode == ViewMode.GRID) Column(touch, horizontalAlignment = Alignment.CenterHorizontally) {
            Thumbnail(thumb, Modifier.fillMaxWidth().aspectRatio(1f), side)
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall)
        } else Row(touch.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(thumb, Modifier.size(if (large) 80.dp else 44.dp), side)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(name)
                if (go != null) Details(thumb)
                if (mode == ViewMode.DETAIL) Text("${thumb.path.parent}", style = MaterialTheme.typography.bodySmall)
            }
            if (go != null) TextButton(go) { Text("Ir") }
        }
    }
    @Composable
    fun result(e: Entry) = cell(e, e.path.name, { open(e) }, { menu(e) }, { reveal(e) })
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
        Text((if (m.indexing) "Buscando… " else "") + if (m.query.isEmpty() && m.filter == null) "${m.index.size} elementos" else "${results.count} resultados",
            Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium)
        if (group != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ m.openGroup = null }) { Text("← Carpetas") }
                Text("${group.dir} (${group.files.size})", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            LazyVerticalGrid(columns, state = m.groupScroll.getOrPut(group.dir) { LazyGridState() }, contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(group.files, key = { it.path.toString() }) { result(it) }
            }
        } else LazyVerticalGrid(columns, state = m.gridState, contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results.folders, key = { "d" + it.path }) { result(it) }
            items(results.groups, key = { "g" + it.dir }) { g ->
                cell(g.files.first(), "${g.dir.name} (${g.files.size})", { m.openGroup = g.dir }, null, null)
            }
        }
    }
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
