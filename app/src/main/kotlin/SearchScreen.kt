@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.duofiles.manager

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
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

class Results(val folders: List<Entry> = emptyList(), val files: List<Entry> = emptyList(),
    /** Los mismos archivos agrupados por carpeta. */
    val groups: List<FolderGroup> = emptyList(),
    /** Cuántos elementos hay para buscar, ya sin los ocultos. */
    val total: Int = 0)

private fun iconOf(mode: ViewMode) = when (mode) {
    ViewMode.LIST -> R.drawable.ic_view_list
    ViewMode.GRID -> R.drawable.ic_view_grid
    ViewMode.DETAIL -> R.drawable.ic_view_detail
}

@Composable
private fun Choice(selected: Boolean, icon: Int, label: String, iconSize: Int, onClick: () -> Unit) =
    Row(Modifier.selectable(selected, onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null)
        Icon(painterResource(icon), label, Modifier.padding(start = 10.dp).size(iconSize.dp))
    }

/** Los archivos encontrados se muestran directamente, sin pasar por su carpeta. */
@Composable
fun SearchScreen(m: BrowserModel) {
    val panel = m.panels[m.active]
    val context = LocalContext.current
    // Cada categoría recuerda su propia vista hasta que se vuelva a cambiar.
    val prefs = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    val chosenViews = remember { mutableStateMapOf<String, ViewSetting>() }
    // Consulta la categoría actual en el momento de usarse.
    fun keyNow() = if (m.recents) "RECENT" else viewKey(activeFilter(m.query, m.filter))
    fun view(): ViewSetting {
        val key = keyNow()
        // «Reciente» y «Carpetas» empiezan como lista.
        val asList = key == "RECENT" || key == SearchFilter.FOLDERS.name
        return chosenViews[key] ?: if (asList && prefs.getString("view_$key", null) == null)
            ViewSetting(ViewMode.LIST, false) else savedView(key) { prefs.all[it] }
    }
    fun setView(next: ViewSetting) {
        val key = keyNow()
        chosenViews[key] = next
        prefs.edit().putString("view_$key", next.mode.name).putBoolean("viewLarge_$key", next.large).apply()
    }
    var choosing by remember { mutableStateOf(false) }
    val results by produceState(m.results, m.query, m.index, m.filter, m.hideHidden, m.operations) {
        val query = m.query; val index = m.index; val type = activeFilter(query, m.filter)
        value = withContext(Dispatchers.Default) {
            val shown = m.visible(index, m.searchBase)
            if (m.recents && query.isEmpty() && type == null) Results(files = shown.sortedByDescending { it.modified }, total = shown.size)
            // «Carpetas» es lo mismo que se ve al entrar al almacenamiento interno.
            else if (type == SearchFilter.FOLDERS) {
                val inside = withContext(Dispatchers.IO) { runCatching { m.visible(m.ops.list(m.root), m.root) }.getOrDefault(emptyList()) }
                val (folders, files) = inside.partition { it.isDirectory }
                Results(folders, files, total = shown.size)
            } else searchHits(shown, query, type).let { Results(it.folders, it.files, groupByFolder(it.files), shown.size) }
        }
        // Si se está arriba del todo, las descargas nuevas deben quedar a la vista.
        if (m.recents && m.gridState.firstVisibleItemIndex == 0 && m.gridState.firstVisibleItemScrollOffset == 0)
            m.gridState.requestScrollToItem(0)
        m.results = value
    }
    val selecting = m.picked.isNotEmpty()
    // Estas funciones consultan el estado en el momento del toque, nunca una copia anterior.
    // Las categorías de archivos se ven por carpetas; al escribir o en «Carpetas», como lista.
    fun grouped() = !m.recents && activeFilter(m.query, m.filter).let { it != null && it != SearchFilter.FOLDERS }
    fun opened(): FolderGroup? = if (grouped()) m.results.groups.firstOrNull { it.dir == m.group } else null
    // Solo lo que está a la vista: «Todo» no debe marcar archivos de otras carpetas.
    // En la lista de carpetas agrupadas, «Todo» abarca los archivos de todas ellas.
    fun all(): List<Path> = (if (grouped()) opened()?.files ?: m.results.groups.flatMap { it.files }
        else m.results.folders + m.results.files).map { it.path }
    fun folderName(dir: Path) = if (dir == m.root) "Almacenamiento interno" else dir.name
    fun back() {
        if (opened() != null) { m.group = null; m.picked = emptySet() } else m.closeSearch()
    }
    fun chosen(): List<Path> = m.picked.let { marked -> all().filter { it in marked } }
    fun toggle(path: Path) { m.picked = m.picked.toggle(path) }
    // Marcar una carpeta agrupada marca sus archivos de esta categoría, no la carpeta del teléfono.
    fun toggleGroup(g: FolderGroup) {
        val paths = g.files.map { it.path }.toSet()
        m.picked = if (m.picked.containsAll(paths)) m.picked.subtract(paths) else m.picked.union(paths)
    }
    fun act(op: Op) {
        val items = chosen()
        if (items.isNotEmpty() && m.free()) m.action = Action(op, items, items.first().parent)
    }
    LaunchedEffect(m.filter, m.query) { m.picked = emptySet() }
    // El historial se relee mientras está a la vista, para que entren las descargas nuevas.
    LaunchedEffect(m.recents, m.operations) {
        while (m.recents) { m.loadRecents(); kotlinx.coroutines.delay(10000) }
    }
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
    // Se compara con lo que había al entrar: el panel puede estar ya dentro de un ZIP.
    val startDir = remember { panel.dir }
    val startZip = remember { panel.zip }
    LaunchedEffect(panel.dir, panel.zip, m.sharing) {
        if (panel.dir != startDir || panel.zip !== startZip || m.sharing != null) m.closeSearch()
    }
    BackHandler { if (m.picked.isNotEmpty()) m.picked = emptySet() else back() }

    fun reveal(e: Entry) {
        m.closeSearch(); m.open(panel, e.path.parent); panel.selected = setOf(e.path); m.action = null
    }
    fun open(e: Entry) {
        if (e.isDirectory) { m.closeSearch(); m.open(panel, e.path) }
        else if (isBackupName(e.path.name)) m.picked = setOf(e.path)
        else if (kindOf(e.path) != null) {
            // Al deslizar se sigue el mismo orden de la cuadrícula (más recientes primero).
            m.viewingOrder = (opened()?.files ?: m.results.files).map { it.path }
            m.viewing = e.path
        }
        else m.openFile(context, e.path) { m.closeSearch(); m.open(panel, e.path.parent); m.openZip(panel, e.path) }
    }

    /** Un resultado con la vista elegida. */
    @Composable
    fun cell(thumb: Entry, key: Path, name: String, click: () -> Unit, go: (() -> Unit)?) {
        val mark = if (m.picked.isNotEmpty()) key in m.picked else null
        // En «Carpetas» se navega como en un panel: cantidad en cada carpeta y sin «Ir».
        val browsing = !m.recents && activeFilter(m.query, m.filter) == SearchFilter.FOLDERS
        val touch = Modifier.fillMaxWidth().combinedClickable(
            onClick = { if (m.picked.isNotEmpty()) toggle(key) else click() }, onLongClick = { toggle(key) })
        val (mode, large) = view()
        // Píxeles de la miniatura según el tamaño en pantalla.
        val side = if (mode == ViewMode.GRID && large) 540 else if (large || mode == ViewMode.GRID) 384 else 192
        if (mode == ViewMode.GRID) Column(touch, horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Thumbnail(thumb, Modifier.fillMaxWidth().aspectRatio(1f), side)
                if (mark != null) SelectCircle(mark)
            }
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall)
        } else if (m.recents) Row(touch.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RecentIcon(thumb, if (large) 64.dp else 48.dp, side)
            RecentText(thumb, mode == ViewMode.DETAIL, Modifier.weight(1f))
            if (mode == ViewMode.DETAIL && go != null && m.picked.isEmpty()) TextButton(go) { Text("Ir") }
            // Casilla fija a la derecha del peso: marca solo este archivo, sin abrir menús.
            Checkbox(key in m.picked, { toggle(key) }, colors = CheckboxDefaults.colors(checkedColor = SelectGreen))
        } else Row(touch.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mark != null) SelectCircle(mark)
            Thumbnail(thumb, Modifier.size(if (large) 80.dp else 44.dp), side)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(name)
                if (go != null) Details(thumb)
                if (mode == ViewMode.DETAIL) Text("${thumb.path.parent}", style = MaterialTheme.typography.bodySmall)
            }
            if (browsing) FolderChildCount(thumb, withLabel = false)
            else if (go != null && m.picked.isEmpty()) TextButton(go) { Text("Ir") }
        }
    }
    @Composable
    fun result(e: Entry) = cell(e, e.path, e.path.name, { open(e) }, { reveal(e) })
    /** Una carpeta de la categoría: portada con su archivo más reciente, nombre y cantidad. */
    @Composable
    fun album(g: FolderGroup) {
        val mark = if (m.picked.isNotEmpty()) g.files.all { it.path in m.picked } else null
        val touch = Modifier.fillMaxWidth().combinedClickable(
            onClick = { if (m.picked.isNotEmpty()) toggleGroup(g) else { m.groupState = LazyGridState(); m.group = g.dir } },
            onLongClick = { toggleGroup(g) })
        val (mode, large) = view()
        val side = if (mode == ViewMode.GRID && large) 540 else if (large || mode == ViewMode.GRID) 384 else 192
        val title = "${folderName(g.dir)} (${g.files.size})"
        if (mode == ViewMode.GRID) Column(touch, horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Thumbnail(g.files.first(), Modifier.fillMaxWidth().aspectRatio(1f), side)
                if (mark != null) SelectCircle(mark)
            }
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall)
        } else Row(touch.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mark != null) SelectCircle(mark)
            Thumbnail(g.files.first(), Modifier.size(if (large) 80.dp else 44.dp), side)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(title)
                if (mode == ViewMode.DETAIL) Text("${g.dir}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    val byFolder = grouped()
    val folder = if (byFolder) results.groups.firstOrNull { it.dir == m.group } else null
    val albums = byFolder && folder == null
    val scroll = if (folder != null) m.groupState else if (albums) m.albumsState else m.gridState
    val current = view()
    val columns = if (current.mode == ViewMode.GRID) GridCells.Adaptive(if (current.large) 160.dp else 104.dp) else GridCells.Fixed(1)

    Column(Modifier.fillMaxSize()) {
        ProgressLine(m)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ back() }) { Text("←") }
            SearchField(m.query, { m.query = it; m.group = null }, Modifier.weight(1f).then(autoKeyboard(m.focusSearch) { m.focusSearch = false }),
                leading = { Icon(painterResource(R.drawable.ic_search), "Buscar", Modifier.size(20.dp)) },
                trailing = { if (m.query.isNotEmpty()) Text("✕", Modifier.clickable { m.query = ""; m.group = null }.padding(8.dp)) })
            IconButton({ choosing = true }) { Icon(painterResource(R.drawable.ic_view_list), "Ver como") }
        }
        if (m.recents) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Reciente", Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleMedium)
            if (m.gone.isNotEmpty()) TextButton({ m.showGone = !m.showGone; m.picked = emptySet() }) {
                Text(if (m.showGone) "Ver descargas" else "No disponibles (${m.gone.size})")
            }
        }
        // Alto justo para las categorías, pegadas al buscador: el espacio es para el contenido.
        Row(Modifier.height(40.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp)) {
            SearchFilter.entries.filter { !m.recents || it != SearchFilter.FOLDERS }.forEach { type ->
                // Con texto escrito ninguna queda marcada; tocar una borra el texto y la muestra.
                FilterChip(activeFilter(m.query, m.filter) == type, {
                    m.group = null; m.albumsState = LazyGridState()
                    if (m.query.isNotEmpty()) { m.query = ""; m.filter = type }
                    else m.filter = if (m.filter == type) null else type
                }, { Text(type.label) })
            }
        }
        if (selecting) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ val every = all().toSet(); m.picked = if (m.picked.containsAll(every)) emptySet() else every }) { Text("Todo") }
            Text("Se seleccionó ${m.picked.size}" + if (!albums) "" else
                " · carpetas: ${results.groups.count { g -> g.files.any { it.path in m.picked } }}", Modifier.weight(1f))
            TextButton({ m.picked = emptySet() }) { Text("Cancelar") }
        } else
        Text((if (m.indexing) "Buscando… " else "") + if (m.recents && m.index.isEmpty() && !m.indexing) "Todavía no se detectaron descargas"
            else if (m.query.isEmpty() && m.filter == null) "${results.total} elementos"
            else if (activeFilter(m.query, m.filter) == SearchFilter.FOLDERS) "${results.folders.size} carpetas · ${results.files.size} archivos"
            else if (folder != null) "${folderName(folder.dir)} (${folder.files.size})"
            else if (albums) "${results.files.size} archivos · ${results.groups.size} carpetas"
            else "${results.folders.size + results.files.size} resultados",
            // Misma altura que la barra de selección: la lista no salta al marcar la primera casilla.
            (if (m.recents) Modifier.heightIn(min = 48.dp).wrapContentHeight() else Modifier).padding(horizontal = 12.dp),
            style = MaterialTheme.typography.labelMedium)
        // Cada lista conserva su posición: al volver de una carpeta o del visor queda donde estaba.
        if (m.recents && m.showGone) GoneList(m.gone, Modifier.weight(1f)) { m.forgetGone() }
        else key(scroll) {
            Row(Modifier.weight(1f)) {
            LazyVerticalGrid(columns, modifier = Modifier.weight(1f).fillMaxHeight(), state = scroll, contentPadding = PaddingValues(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (albums) items(results.groups, key = { "g" + it.dir }) { album(it) }
                else {
                    items(results.folders, key = { "d" + it.path }) { result(it) }
                    items(folder?.files ?: results.files, key = { "f" + it.path }) { result(it) }
                }
            }
            FastScrollbar(scroll)
            }
        }
        if (selecting) ActionBar(m, { chosen() }, act = { act(it) }) {
            val shareable = chosen().filter { !Files.isDirectory(it) }
            if (shareable.isNotEmpty()) share(context, shareable)
        }
    }
    Actions(m)
    if (choosing) ModalBottomSheet({ choosing = false }) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            // El título dice a qué categoría se le está cambiando la vista.
            Text("Ver · ${if (m.recents) "Reciente" else activeFilter(m.query, m.filter)?.label ?: "Todo"}", color = MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                ViewMode.entries.forEach { v ->
                    Choice(view().mode == v, iconOf(v), v.label, 28) { setView(view().copy(mode = v)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                listOf(false, true).forEach { big ->
                    Choice(view().large == big, R.drawable.ic_view_image, if (big) "Grandes" else "Pequeñas", if (big) 36 else 24) {
                        setView(view().copy(large = big))
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Otros", color = MaterialTheme.colorScheme.primary)
            // Vale para todo: uno o dos paneles, el buscador y al elegir carpeta.
            Row(Modifier.fillMaxWidth().toggleable(m.hideHidden) { m.changeHidden(it) }.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Ocultar archivos ocultos", Modifier.weight(1f))
                Checkbox(m.hideHidden, null, colors = CheckboxDefaults.colors(checkedColor = SelectGreen))
            }
        }
    }
}
