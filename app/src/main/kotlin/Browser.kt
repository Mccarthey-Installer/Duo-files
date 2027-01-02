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
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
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
    var loaded by mutableStateOf<Path?>(null)
    var entries by mutableStateOf(listOf<Entry>())
    var selected by mutableStateOf(setOf<Path>())
    /** Nombres recién copiados o movidos a esta carpeta: en verde hasta salir de ella. */
    var arrived by mutableStateOf(setOf<String>())
    /** Archivo o carpeta recién creado; se marca hasta abrirlo o salir de la carpeta. */
    var created: String? = null
    /** Nombre al que falta desplazar la lista. */
    var scrollTo by mutableStateOf<String?>(null)
    /** No null mientras se navega dentro de un ZIP. */
    var zip by mutableStateOf<ZipView?>(null)
    val history = ArrayList<Path>()
    private val positions = HashMap<Path, LazyListState>()
    fun scroll(path: Path) = positions.getOrPut(path) { LazyListState() }
}

class BrowserModel(app: Application) : AndroidViewModel(app) {
    val root: Path = Environment.getExternalStorageDirectory().toPath()
    val panels = listOf(Panel(root), Panel(root))
    // El segundo panel es el predeterminado.
    var active by mutableStateOf(1)
    var busy by mutableStateOf(false)
    /** De 0 a 1 mientras una operación tarda lo suficiente para mostrarlo; si no, null. */
    var progress by mutableStateOf<Float?>(null)
        private set
    /** Un solo panel: solo entonces se elige el destino en el explorador. */
    var single by mutableStateOf(false)
    /** El buscador, sus categorías y «Reciente» se comportan como un solo panel. */
    val onePanel get() = single || searching
    var operations by mutableStateOf(0)
    /** Selección del buscador. Vive aquí para que celdas y botones lean siempre el valor actual. */
    var picked by mutableStateOf(setOf<Path>())
    var message by mutableStateOf<String?>(null)
    /** Solo existe si quedó algo sin eliminar. */
    var deleteReport by mutableStateOf<DeleteReport?>(null)
    var viewing by mutableStateOf<Path?>(null)
    /** Orden que se veía al abrir el visor; null = el de la carpeta. */
    var viewingOrder: List<Path>? = null
    var action by mutableStateOf<Action?>(null)
    var sharing by mutableStateOf<List<Path>?>(null)
    var searching by mutableStateOf(false)
    /** «Reciente»: el buscador mostrando el historial de descargas. */
    var recents by mutableStateOf(false)
    var showGone by mutableStateOf(false)
    var gone by mutableStateOf(listOf<Download>())
    private val downloads by lazy { downloadLog(getApplication<Application>(), root) }
    private val dates get() = mediaDates(getApplication<Application>())
    /** Última lista de «Reciente», lista para mostrarse al entrar. */
    private var recent = listOf<Entry>()
    /** Solo al entrar con «Buscar»: abre el teclado una vez. */
    var focusSearch = false
    var query by mutableStateOf("")
    var filter by mutableStateOf<SearchFilter?>(null)
    var index by mutableStateOf(listOf<Entry>())
    val gridState = LazyGridState()
    /** Categoría agrupada: carpeta abierta (null = lista de carpetas) y la posición de cada lista. */
    var group by mutableStateOf<Path?>(null)
    var albumsState = LazyGridState()
    var groupState = LazyGridState()
    /** Se conservan mientras dura la búsqueda para volver al mismo sitio tras cerrar el visor. */
    var results = Results()
    var zipPrompt by mutableStateOf<ZipPrompt?>(null)
    var apkPrompt by mutableStateOf<Path?>(null)
    val zipCache: java.io.File = java.io.File(app.cacheDir, "incoming/zip")
    /** Archivos temporales extraídos de un ZIP → origen para guardar de vuelta. */
    val zipOrigins = mutableMapOf<Path, ZipEditOrigin>()
    var indexing by mutableStateOf(false)
    private var indexJob: Job? = null
    private val cancel = AtomicBoolean()
    val ops = FileOps(cancelled = { cancel.get() })
    fun cancelled() = cancel.get()

    private val ui = app.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)
    /** Casilla «Otros»: no mostrar lo que empieza con punto. */
    var hideHidden by mutableStateOf(ui.getBoolean("hideHidden", true).also { FolderSizes.hideHidden = it })
        private set
    fun changeHidden(hide: Boolean) {
        hideHidden = hide; FolderSizes.hideHidden = hide
        ui.edit().putBoolean("hideHidden", hide).apply()
        FolderSizes.invalidate(); refresh()
    }
    /** [entries] sin lo oculto, si así está elegido. */
    fun visible(entries: List<Entry>, base: Path) = if (!hideHidden) entries else entries.filterNot { isHidden(it.path, base) }
    /** Carpeta donde empezó la búsqueda: lo oculto se juzga a partir de ella. */
    var searchBase: Path = root
        private set

    init { zipCache.deleteRecursively(); refresh(); viewModelScope.launch { readHistory() } }

    fun open(p: Panel, dir: Path, record: Boolean = true) {
        if (record && dir != p.dir) p.history.add(p.dir)
        if (dir != p.dir) { p.arrived = emptySet(); p.created = null; p.scrollTo = null }
        p.dir = dir; p.selected = emptySet(); closeZip(p); refresh()
    }
    fun back(p: Panel) {
        if (p.zip != null) zipUp(p)
        else if (p.history.isNotEmpty()) open(p, p.history.removeAt(p.history.lastIndex), false)
        else if (p.dir != root) open(p, p.dir.parent, false)
    }

    fun refresh() = panels.forEach { p ->
        viewModelScope.launch {
            val dir = p.dir
            val marked = p.arrived
            val result = withContext(Dispatchers.IO) { runCatching { visible(ops.list(dir), dir) } }
            if (dir != p.dir) return@launch
            p.entries = result.getOrDefault(emptyList()); p.loaded = dir
            val paths = p.entries.mapTo(HashSet()) { it.path }
            p.selected = p.selected.filter { it in paths }.toSet()
            // Se olvidan las marcas de lo que ya no está (borrado o renombrado).
            val present = p.entries.map { it.path.name }.toSet()
            p.arrived = p.arrived - marked.filterNot { it in present }.toSet()
            result.onFailure { message = "No se puede leer la carpeta: ${it.message}" }
        }
    }

    /** Se llegó al buscador principal escribiendo o tocando una categoría desde «Reciente». */
    var fromRecents = false
    /**
     * «Reciente» solo es el historial. Escribir o elegir categoría usa el buscador principal
     * (todo el almacenamiento); al borrar y quitar la categoría vuelve el historial.
     */
    fun searchAs(text: String, type: SearchFilter?) {
        val plain = text.isEmpty() && type == null
        if (recents && !plain) {
            search(root); fromRecents = true; picked = emptySet()
            viewModelScope.launch { gridState.scrollToItem(0) }
        } else if (fromRecents && plain) openRecents()
        query = text; filter = type; group = null
    }

    fun openRecents() {
        fromRecents = false; picked = emptySet()
        searchBase = root
        indexJob?.cancel(); index = recent; results = Results(files = recent); group = null; filter = null; query = ""
        showGone = false; focusSearch = false; indexing = recent.isEmpty(); recents = true; searching = true
        viewModelScope.launch { gridState.scrollToItem(0) }
    }
    /** Lee el historial guardado, sin recorrer las carpetas. */
    private suspend fun readHistory() {
        val (saved, missing) = withContext(Dispatchers.IO) {
            runCatching { downloads.saved(100).asEntries() to downloads.gone() }.getOrNull()
        } ?: return
        if (recent.isEmpty()) { recent = saved; gone = missing }
        if (recents && index.isEmpty() && saved.isNotEmpty()) { index = saved; indexing = false }
    }
    /** Recorre las carpetas en segundo plano y deja la lista al día. */
    private suspend fun scanHistory(): Boolean {
        val (present, missing) = withContext(Dispatchers.IO) {
            runCatching {
                if (!busy) downloads.scan(dates, ::systemChange)
                downloads.downloads().asEntries() to downloads.gone()
            }.getOrNull()
        } ?: return false
        recent = present; gone = missing
        return true
    }
    suspend fun loadRecents() {
        if (index.isEmpty()) readHistory()
        val done = scanHistory()
        if (!recents) return
        if (done) index = recent
        indexing = false
    }
    /** Anota descargas aunque no se entre en «Reciente». */
    fun recordDownloads() {
        if (!busy) viewModelScope.launch { scanHistory() }
    }
    /** Lo borrado desde el visor no debe reaparecer al volver a entrar. */
    fun removed(path: Path) { index = index.filterNot { it.path == path }; recent = recent.filterNot { it.path == path } }
    fun forgetGone() {
        viewModelScope.launch { withContext(Dispatchers.IO) { runCatching { downloads.forgetGone() } }; gone = emptyList(); showGone = false }
    }
    /** Después de mover o renombrar, el historial apunta al sitio nuevo. */
    fun followDownload(from: Path, to: Path) { runCatching { downloads.relocate(from, to) } }

    fun search(from: Path) {
        fromRecents = false; recents = false; searchBase = from
        indexJob?.cancel(); index = emptyList(); results = Results(); indexing = true; searching = true
        group = null; albumsState = LazyGridState()
        indexJob = viewModelScope.launch {
            val job = coroutineContext[Job]!!
            withContext(Dispatchers.IO) {
                runCatching { indexTree(from, { !job.isActive }) { batch ->
                    viewModelScope.launch { if (job.isActive) index = index + batch }
                } }
            }
            indexing = false
        }
    }
    fun closeSearch() { indexJob?.cancel(); searching = false; recents = false; fromRecents = false; query = ""; filter = null; picked = emptySet(); index = emptyList(); results = Results(); group = null }

    fun markArrived(p: Panel, dir: Path, names: Collection<String>) {
        if (p.dir == dir) p.arrived = p.arrived.union(names)
    }

    /** Lleva el panel activo a [dir] y marca en verde lo que llegó, hasta salir de esa carpeta. */
    fun reveal(dir: Path, names: List<String>) {
        if (names.isEmpty()) return
        val fromOutside = searching
        closeSearch(); sharing = null
        val p = if (fromOutside) preferredPanel() else panels[active]
        open(p, dir)
        p.arrived = p.arrived.union(names); p.scrollTo = names.first()
    }

    /**
     * Lo que llega de fuera de los paneles (buscador, «Reciente», «Abrir con») se abre en el
     * segundo panel; con un solo panel, en el que está a la vista.
     */
    fun preferredPanel(): Panel {
        if (!single) active = 1
        return panels[active]
    }
    fun openFolderOutside(dir: Path) { closeSearch(); open(preferredPanel(), dir) }
    fun openZipOutside(zip: Path) {
        closeSearch()
        val p = preferredPanel()
        open(p, zip.parent); openZip(p, zip)
    }

    /** Si el ZIP quedó en la carpeta del otro panel, se muestra ahí y no se mueve el actual. */
    fun showZip(zip: Path) {
        val dir = zip.parent
        val other = panels[1 - active]
        if (!onePanel && panels[active].dir != dir && other.dir == dir && other.zip == null) active = 1 - active
        reveal(dir, listOf(zip.name))
    }

    /**
     * Corre [block] midiendo lo que procesa de [work]. Nada espera a la barra: solo aparece
     * si pasado un momento la operación sigue, y muestra lo que de verdad lleva.
     */
    private suspend fun <T> tracked(work: () -> Long, block: () -> T): Result<T> {
        var watch: Job? = null
        val result = withContext(Dispatchers.IO) {
            val meter = Meter(runCatching(work).getOrDefault(0L))
            if (meter.total > 0) watch = viewModelScope.launch {
                kotlinx.coroutines.delay(400)
                while (true) { progress = meter.fraction; kotlinx.coroutines.delay(100) }
            }
            runCatching { measured(meter, block) }
        }
        watch?.cancel(); progress = null
        return result
    }

    /** Moviendo dentro del mismo almacenamiento solo cambia el nombre: es inmediato y no hay qué medir. */
    private fun transferWork(items: List<Path>, to: Path, move: Boolean) = items.sumOf {
        if (!move) treeBytes(it)
        else if (android.system.Os.stat(it.toString()).st_dev == android.system.Os.stat(to.toString()).st_dev) 0L
        else treeBytes(it) * 2
    }

    /** Copia o mueve sin reemplazar nunca: si el nombre ya existe, quedan los dos. */
    fun transfer(items: List<Path>, to: Path, move: Boolean, done: (List<String>) -> Unit) {
        val arrived = java.util.concurrent.ConcurrentLinkedQueue<String>()
        if (!free()) return
        busy = true; cancel.set(false)
        viewModelScope.launch {
            // Sin revisar antes las carpetas de descarga: eso era lo que demoraba.
            tracked({ transferWork(items, to, move) }) { ops.transfer(items, to, move, Conflict.KEEP_BOTH) { arrived.add(it) } }
                .onFailure { message = it.message ?: it.toString() }
            val names = arrived.toList()
            done(names)
            busy = false; operations++; FolderSizes.invalidate(); refresh()
            // El historial se pone al día después, sin hacer esperar.
            withContext(Dispatchers.IO) {
                runCatching {
                    downloads.created(names.map { to.resolve(it) })
                    if (move) items.forEach { from ->
                        val name = if (from.name in names) from.name else names.singleOrNull().takeIf { items.size == 1 }
                        if (name != null) followDownload(from, to.resolve(name))
                    }
                }
            }
            recordDownloads()
        }
    }

    /** Carpeta abierta en el otro panel; null (con aviso) si ahí hay un ZIP, donde no se puede escribir. */
    fun otherPanelFolder(): Path? {
        val receiver = panels[1 - active]
        if (receiver.zip == null) return receiver.dir
        message = "El otro panel está dentro de un ZIP. Salí del ZIP y abrí la carpeta de destino."
        return null
    }

    /** Doble panel: copiar o mover va directo a la carpeta abierta en el otro panel. */
    fun sendToOtherPanel(items: List<Path>, move: Boolean) {
        if (items.isEmpty() || !free()) return
        val to = otherPanelFolder() ?: return
        val source = panels[active]
        val receiver = panels[1 - active]
        when {
            items.any { it.parent == to } -> message = "El archivo ya está en la carpeta del otro panel. Abrí ahí otra carpeta."
            items.any { java.nio.file.Files.isDirectory(it) && to.startsWith(it) } ->
                message = "Una carpeta no se puede ${if (move) "mover" else "copiar"} dentro de sí misma."
            else -> {
                source.selected = emptySet()
                transfer(items, to, move) { names -> showArrived(receiver, to, names) }
            }
        }
    }

    /** Marca en verde lo llegado a un panel y baja hasta ello. */
    fun showArrived(p: Panel, dir: Path, names: List<String>) {
        markArrived(p, dir, names)
        if (p.dir == dir) p.scrollTo = names.firstOrNull()
    }

    fun showCreated(p: Panel, dir: Path, name: String) {
        if (p.dir != dir) return
        markArrived(p, dir, listOf(name)); p.created = name; p.scrollTo = name
    }

    /** Al abrir lo recién creado vuelve a su color normal. */
    fun opened(p: Panel, name: String) {
        if (p.created != name) return
        p.created = null; p.arrived = p.arrived.filterNot { it == name }.toSet()
    }

    /** false (con aviso) mientras otra operación no haya terminado. */
    fun free(): Boolean {
        if (busy) message = "Todavía se está terminando la operación anterior."
        return !busy
    }

    /**
     * [after] corre apenas termina [block], también si falla a medias. [outputs] es lo que creó:
     * se anota después, sin hacer esperar, para que no cuente como descarga.
     */
    fun run(after: () -> Unit = {}, outputs: () -> List<Path> = { emptyList() }, work: () -> Long = { 0L }, block: () -> Unit) {
        if (!free()) return
        busy = true; cancel.set(false)
        viewModelScope.launch {
            tracked(work, block).onFailure { message = it.message ?: it.toString() }
            after()
            busy = false; operations++; FolderSizes.invalidate(); refresh()
            withContext(Dispatchers.IO) { runCatching { downloads.created(outputs()) } }
            recordDownloads()
        }
    }

    /** Lo que ya era una descarga lo sigue siendo con su nombre nuevo. */
    fun rename(from: Path, name: String) {
        val to = from.resolveSibling(name)
        run(outputs = {
            if (java.nio.file.Files.exists(to) && downloads.downloads().none { it.path.startsWith(to) }) listOf(to) else emptyList()
        }) { ops.rename(from, name); followDownload(from, to) }
    }

    /** Primero borra y comprueba; la lista se actualiza después, con lo que de verdad quedó. */
    fun delete(items: List<Path>) {
        if (busy) { message = "Hay otra operación en curso. No se eliminó nada: esperá a que termine."; return }
        busy = true; cancel.set(false)
        viewModelScope.launch {
            val result = tracked({ items.sumOf { treeCount(it) } }) { ops.deleteAll(items) }
            result.onSuccess { report ->
                // Avisa a Android para que otras aplicaciones no sigan listando lo borrado.
                report.removed.chunked(500).forEach { group ->
                    android.media.MediaScannerConnection.scanFile(getApplication<Application>(),
                        group.map { it.toString() }.toTypedArray(), null, null)
                }
                if (report.pending.isNotEmpty()) deleteReport = report
            }.onFailure { message = "No se pudo completar la eliminación: ${it.message}" }
            busy = false; operations++; FolderSizes.invalidate(); refresh(); recordDownloads()
        }
    }
}

@Composable
fun Browser(dark: Boolean, toggleTheme: () -> Unit) {
    val m: BrowserModel = viewModel()
    val context = LocalContext.current
    val viewing = m.viewing
    // Al volver a la app se releen las carpetas (ya no hay botón de actualizar).
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused) { FolderSizes.invalidate(); m.refresh(); m.recordDownloads() } }
    if (viewing != null) {
        val origin = m.zipOrigins[viewing]
        val temporary = origin == null && viewing.startsWith(m.zipCache.toPath())
        Viewer(viewing, dark, order = m.viewingOrder,
            exportTo = if (temporary) Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).toPath() else null,
            zipOrigin = origin,
            deleted = { gone -> m.removed(gone) }) {
            m.viewing = null; m.viewingOrder = null; m.zipOrigins.remove(viewing)
            FolderSizes.invalidate(); m.refresh()
        }
        return
    }
    // Va después del visor para no cerrar un editor con cambios sin guardar.
    val incoming = Incoming.file
    LaunchedEffect(incoming) { if (incoming != null) { Incoming.file = null; m.showIncoming(incoming) } }
    if (m.searching) { SearchScreen(m); return }
    val sharing = m.sharing
    if (sharing != null) { ShareScreen(m, sharing); return }

    val p = m.panels[m.active]
    BackHandler(p.zip != null || p.selected.isNotEmpty() || p.history.isNotEmpty() || p.dir != m.root) {
        val marked = p.zip?.takeIf { it.selected.isNotEmpty() }
        if (marked != null) marked.selected = emptySet()
        else if (p.selected.isNotEmpty()) p.selected = emptySet() else m.back(p)
    }
    Column(Modifier.fillMaxSize()) {
        ProgressLine(m)
        val marked = p.zip?.takeIf { it.selected.isNotEmpty() }
        // El encabezado de selección va arriba, para el panel activo.
        if (marked != null) {
            val children = zipChildren(marked.items, marked.inner).map { it.path }.toSet()
            SelectionHeader(marked.selected, { children }, count = children.count { it in marked.selected }) { marked.selected = it }
        } else if (p.selected.isNotEmpty())
            SelectionHeader(p.selected, { p.entries.map { it.path }.toSet() }, count = p.visibleSelection.size) { p.selected = it }
        Row(Modifier.weight(1f)) {
            m.panels.forEachIndexed { i, panel ->
                val zip = panel.zip
                // Una sola línea entre los dos paneles; el activo se distingue por su encabezado.
                if (!m.single && i > 0) VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                val area = Modifier.weight(1f).onTouch { m.active = i }
                if (!m.single || i == m.active) if (zip != null) ZipPanel(m, panel, zip, i == m.active, area) { m.active = i }
                else PanelView(panel, i == m.active, m.single, area,
                    up = { m.active = i; if (panel.dir != m.root) m.open(panel, panel.dir.parent) },
                    back = { m.active = i; m.back(panel) },
                    tap = { e ->
                        m.active = i
                        if (panel.selected.isEmpty()) m.opened(panel, e.path.name)
                        if (panel.selected.isNotEmpty()) panel.selected = panel.selected.toggle(e.path)
                        else if (e.isDirectory) m.open(panel, e.path)
                        else if (isBackupName(e.path.name)) panel.selected = setOf(e.path)
                        else m.openFile(context, e.path) { m.openZip(panel, e.path) }
                    },
                    hold = { e -> m.active = i; panel.selected = panel.selected.add(e.path) })
            }
        }
        if (marked != null) ZipSelectionBar(m, p, marked)
        else if (p.selected.isEmpty())
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton({ m.focusSearch = true; m.search(m.root) }) { Text("🔍 Buscar") }
                ToolbarIcon(R.drawable.ic_add, "Crear", p.zip == null) { if (m.free()) m.action = Action(Op.NEW_FOLDER, emptyList(), p.dir) }
                TextButton({ m.single = !m.single }) { Text(if (m.single) "◫ Doble" else "▢ Uno") }
                TextButton(toggleTheme) { Text("Tema") }
                TextButton({ m.openRecents() }) { Text("Reciente") }
            }
        else {
            ActionBar(m, { p.visibleSelection }, act = { if (m.free()) m.action = m.actionFor(it)
            }) {
                val items = p.visibleSelection
                val files = items.filter { !java.nio.file.Files.isDirectory(it) }
                if (files.size < items.size) m.message = "Las carpetas no se pueden compartir. Comprimilas primero."
                else if (files.size == 1) { share(context, files); p.selected = emptySet() }
                else m.sharing = files
            }
        }
    }
    Actions(m)
    ZipPasswordDialog(m)
    ApkDialog(m)
}

/** Avisa de cualquier toque, también en el espacio vacío, sin quitárselo a lo que haya debajo. */
private fun Modifier.onTouch(action: () -> Unit) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) action()
    }
}

/** Línea fina con el porcentaje real; no ocupa nada si no hay nada que esperar. */
@Composable
fun ProgressLine(m: BrowserModel) {
    val value = m.progress ?: return
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(3.dp).background(colors.surfaceVariant)) {
            Box(Modifier.fillMaxWidth(value).height(3.dp).background(colors.primary))
        }
        Text("${(value * 100).toInt()} %", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ToolbarIcon(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, Modifier.padding(horizontal = 4.dp).size(52.dp), enabled = enabled) {
        Icon(painterResource(icon), label, Modifier.size(32.dp))
    }


@Composable
private fun PanelView(panel: Panel, active: Boolean, single: Boolean, modifier: Modifier,
                      up: () -> Unit, back: () -> Unit, tap: (Entry) -> Unit, hold: (Entry) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val green = if (colors.surface.luminance() < 0.5f) Color(0xFF6EDC82) else Color(0xFF146C2E)
    val folders = panel.entries.count { it.isDirectory }
    val files = panel.entries.size - folders
    val audio = panel.entries.count { !it.isDirectory && it.path.ext in audioExtensions }
    Column(modifier.fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().background(if (active) colors.primaryContainer else colors.surfaceVariant)) {
            Text("‹", Modifier.clickable(onClick = back).padding(12.dp), style = MaterialTheme.typography.titleLarge)
            Text("↑ ${panel.dir}", Modifier.weight(1f).clickable(onClick = up).padding(8.dp),
                style = MaterialTheme.typography.labelMedium)
        }
        // Contador de contenido (un panel y doble panel).
        if (panel.loaded == panel.dir) {
            val summary = buildString {
                if (folders > 0) append("$folders carpeta${if (folders == 1) "" else "s"}")
                if (folders > 0 && files > 0) append(" · ")
                if (files > 0) {
                    append("$files archivo${if (files == 1) "" else "s"}")
                    if (audio > 0 && audio == files) append(" (canciones)")
                    else if (audio > 0) append(" · $audio canción${if (audio == 1) "" else "es"}")
                }
                if (isEmpty()) append("Vacío")
            }
            Text(summary, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
        // Espera a que la lista ya incluya lo creado.
        LaunchedEffect(panel.scrollTo, panel.entries, panel.loaded) {
            if (panel.loaded != panel.dir) return@LaunchedEffect
            val at = panel.entries.indexOfFirst { it.path.name == panel.scrollTo }
            if (at >= 0) { panel.scroll(panel.dir).scrollToItem(at); panel.scrollTo = null }
        }
        if (panel.loaded == panel.dir) Compact { LazyColumn(state = panel.scroll(panel.dir)) {
            items(panel.entries, key = { it.path.toString() }) { e ->
                Row(Modifier.fillMaxWidth()
                    .background(if (e.path in panel.selected) colors.secondaryContainer else colors.surface)
                    .combinedClickable(onClick = { tap(e) }, onLongClick = { hold(e) }).padding(6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Thumbnail(e)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        val tint = if (e.path.name in panel.arrived) green else Color.Unspecified
                        Text(e.path.name, maxLines = 3, style = MaterialTheme.typography.bodyMedium, color = tint)
                        Details(e, tint)
                    }
                    // Cantidad de elementos dentro de cada carpeta.
                    if (e.isDirectory) {
                        FolderChildCount(e, withLabel = single,
                            tint = if (e.path.name in panel.arrived) green else Color.Unspecified)
                    }
                }
            }
        } }
    }
}

val audioExtensions = setOf("mp3", "wav", "flac", "aac", "m4a", "ogg")
fun icon(e: Entry) = if (isBackupName(e.path.name)) "🕘" else if (e.isDirectory) "📁" else if (e.path.ext in audioExtensions) "🎵" else when (kindOf(e.path)) {
    Kind.TEXT -> "📝"; Kind.IMAGE -> "🖼️"; Kind.MEDIA -> "🎬"; Kind.PDF -> "📕"
    null -> if (e.path.ext == "apk") "📦" else "📄"
}
fun sizeText(b: Long) = formatSize(b)
