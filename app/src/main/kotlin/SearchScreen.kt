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
import androidx.compose.ui.platform.LocalDensity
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
    var sort by remember { mutableStateOf(prefs.getString("sort", null) ?: "Fecha") }
    var ascending by remember { mutableStateOf(prefs.getBoolean("sortUp", false)) }
    fun <T> ordered(list: List<T>, name: (T) -> String, date: (T) -> Long, size: (T) -> Long): List<T> {
        val sorted = when (sort) { "Nombre" -> list.sortedBy { name(it).lowercase() }; "Tamaño" -> list.sortedBy(size); else -> list.sortedBy(date) }
        return if (ascending) sorted else sorted.asReversed()
    }
    fun sortFiles(list: List<Entry>) = ordered(list, { it.path.name }, { it.modified }, { it.size })
    val files = remember(group, sort, ascending) { sortFiles(group?.files.orEmpty()) }
    val groups = remember(results, sort, ascending) {
        ordered(results.groups, { it.dir.name }, { g -> g.files.maxOf { it.modified } }, { g -> g.files.sumOf { it.size } })
    }
    var picked by remember(m.openGroup, m.filter, m.query) { mutableStateOf(setOf<Path>()) }
    val selecting = picked.isNotEmpty()
    val all = if (group != null) files.map { it.path } else results.folders.map { it.path } + groups.map { it.dir }
    // Seleccionar una carpeta de resultados abarca solo los archivos encontrados en ella, no lo demás.
    val chosen = if (group != null) files.map { it.path }.filter { it in picked }
        else results.folders.map { it.path }.filter { it in picked } + groups.filter { it.dir in picked }.flatMap { g -> g.files.map { it.path } }
    fun toggle(path: Path) { picked = if (path in picked) picked - path else picked + path }
    // Tras borrar o mover se quitan de los resultados los que ya no existen.
    val seen = remember { m.operations }
    LaunchedEffect(m.operations) {
        if (m.operations == seen) return@LaunchedEffect
        picked = emptySet()
        val old = m.index
        val gone = withContext(Dispatchers.IO) { old.filterNot { Files.exists(it.path) }.map { it.path }.toSet() }
        m.index = m.index.filterNot { it.path in gone }
    }
    val startDir = remember { panel.dir }
    LaunchedEffect(panel.dir, panel.zip) { if (panel.dir != startDir || panel.zip != null) m.closeSearch() }
    BackHandler { if (selecting) picked = emptySet() else if (group != null) m.openGroup = null else m.closeSearch() }
    fun act(op: Op) {
        if (chosen.isNotEmpty() && !m.busy) m.action = Action(op, chosen, chosen.first().parent, m.panels[1 - m.active].dir)
    }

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
            m.viewingOrder = results.groups.firstOrNull { it.dir == e.path.parent }?.let { g -> sortFiles(g.files).map { it.path } }
            m.viewing = e.path
        }
        else if (e.path.ext == "apk") openWith(context, e.path)
        else if (e.path.ext == "zip") { m.closeSearch(); m.open(panel, e.path.parent); m.openZip(panel, e.path) }
        else reveal(e)
    }

    val density = LocalDensity.current
    fun px(dp: Int) = with(density) { dp.dp.roundToPx() }
    /** Un resultado o una carpeta con resultados, con la vista elegida. */
    @Composable
    fun cell(thumb: Entry, key: Path, name: String, count: Int?, folder: Boolean, click: () -> Unit) {
        val mark = if (selecting) key in picked else null
        val touch = Modifier.fillMaxWidth().combinedClickable(
            onClick = { if (selecting) toggle(key) else click() }, onLongClick = { toggle(key) })
        if (mode == ViewMode.GRID) {
            if (folder) FolderCard(thumb, name, count, px(if (large) 130 else 100), mark, touch)
            else FileTile(thumb, px(if (large) 100 else 80).coerceAtLeast(192), mark, touch)
        } else Row(touch.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mark != null) SelectCircle(mark)
            Thumbnail(thumb, Modifier.size(if (large) 80.dp else 44.dp), px(if (large) 80 else 44).coerceAtLeast(192))
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(if (count == null) name else "$name ($count)")
                if (count == null) Details(thumb)
                if (mode == ViewMode.DETAIL) Text("${key.parent}", style = MaterialTheme.typography.bodySmall)
            }
            if (count == null && !selecting) TextButton({ reveal(thumb) }) { Text("Ir") }
        }
    }
    val fileColumns = GridCells.Fixed(if (mode != ViewMode.GRID) 1 else if (large) 4 else 5)
    val folderColumns = GridCells.Fixed(if (mode != ViewMode.GRID) 1 else if (large) 3 else 4)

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
        if (selecting) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ picked = if (picked.size == all.size) emptySet() else all.toSet() }) { Text("Todo") }
            Text("Se seleccionó ${picked.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton({ picked = emptySet() }) { Text("Cancelar") }
        }
        if (m.filter != null || m.query.isNotEmpty()) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ m.closeSearch() }) { Text("🏠") }
                    Text("›")
                    TextButton({ m.openGroup = null }) { Text(m.filter?.label ?: "Resultados") }
                    if (group != null) Text("›  ${group.dir.name}", Modifier.weight(1f), maxLines = 1, color = MaterialTheme.colorScheme.primary)
                    else {
                        Spacer(Modifier.weight(1f))
                        Text(sizeText(results.groups.sumOf { g -> g.files.sumOf { it.size } }), Modifier.padding(end = 16.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.End) {
                TextButton({
                    sort = when (sort) { "Fecha" -> "Nombre"; "Nombre" -> "Tamaño"; else -> "Fecha" }
                    prefs.edit().putString("sort", sort).apply()
                }) { Text("≡↓ $sort") }
                TextButton({ ascending = !ascending; prefs.edit().putBoolean("sortUp", ascending).apply() }) {
                    Text(if (ascending) "↑" else "↓")
                }
            }
        }
        if (m.busy) Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(Modifier.weight(1f).padding(16.dp))
            TextButton({ m.cancel() }) { Text("Cancelar") }
        }
        if (group != null) LazyVerticalGrid(fileColumns, Modifier.weight(1f), m.groupScroll.getOrPut(group.dir) { LazyGridState() },
            PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(files, key = { it.path.toString() }) { e -> cell(e, e.path, e.path.name, null, false) { open(e) } }
        } else LazyVerticalGrid(folderColumns, Modifier.weight(1f), m.gridState, PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results.folders, key = { "d" + it.path }) { e -> cell(e, e.path, e.path.name, null, true) { open(e) } }
            items(groups, key = { "g" + it.dir }) { g ->
                cell(sortFiles(g.files).first(), g.dir, g.dir.name, g.files.size, true) { m.openGroup = g.dir }
            }
        }
        if (selecting) Surface(Modifier.fillMaxWidth().padding(8.dp), RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(horizontalArrangement = Arrangement.SpaceEvenly) {
                if (group != null) {
                    BarAction(null, "→", "Mover") { act(Op.MOVE) }
                    BarAction(null, "⧉", "Copiar") { act(Op.COPY) }
                } else BarAction(null, "ⓘ", "Detalles") { act(Op.INFO) }
                BarAction(R.drawable.ic_share, "", "Compartir") {
                    val shareable = chosen.filter { !Files.isDirectory(it) }
                    if (shareable.isNotEmpty()) share(context, shareable)
                }
                BarAction(R.drawable.ic_delete, "", "Eliminar") { act(Op.DELETE) }
                BarAction(null, "⋮", "Más") { act(Op.MENU) }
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
