@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.duofiles.manager

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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

private class Results(val folders: List<Entry> = emptyList(), val groups: List<FolderGroup> = emptyList(), val count: Int = 0)

/** Los archivos encontrados se muestran agrupados por la carpeta en la que están. */
@Composable
fun SearchScreen(m: BrowserModel) {
    val panel = m.panels[m.active]
    val context = LocalContext.current
    val results by produceState(Results(), m.query, m.index, m.filter) {
        val query = m.query; val index = m.index; val type = m.filter
        value = withContext(Dispatchers.Default) {
            val found = index.filter { matchesSearch(it.path.name, it.isDirectory, query, type) }
            val (folders, files) = found.partition { it.isDirectory }
            Results(folders, groupByFolder(files), found.size)
        }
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
        else if (kindOf(e.path) != null) m.viewing = e.path
        else if (e.path.ext == "apk") openWith(context, e.path)
        else if (e.path.ext == "zip") { m.closeSearch(); m.open(panel, e.path.parent); m.openZip(panel, e.path) }
        else reveal(e)
    }

    @Composable
    fun row(e: Entry) {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = { open(e) }, onLongClick = { menu(e) }).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(e)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(e.path.name)
                Details(e)
            }
            TextButton({ reveal(e) }) { Text("Ir") }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton({ m.closeSearch() }) { Text("←") }
            OutlinedTextField(m.query, { m.query = it; m.openGroup = null }, Modifier.weight(1f), singleLine = true,
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), "Buscar") },
                trailingIcon = { if (m.query.isNotEmpty()) TextButton({ m.query = "" }) { Text("✕") } })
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
            LazyColumn { items(group.files, key = { it.path.toString() }) { row(it) } }
        } else LazyVerticalGrid(GridCells.Adaptive(104.dp), state = m.gridState, contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results.folders, key = { "d" + it.path }, span = { GridItemSpan(maxLineSpan) }) { row(it) }
            items(results.groups, key = { "g" + it.dir }) { g ->
                Column(Modifier.combinedClickable(onClick = { m.openGroup = g.dir }), horizontalAlignment = Alignment.CenterHorizontally) {
                    Thumbnail(g.files.first(), Modifier.fillMaxWidth().aspectRatio(1f), side = 384)
                    Text("${g.dir.name} (${g.files.size})", maxLines = 2, overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
