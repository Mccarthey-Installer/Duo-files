@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.duofiles.manager

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.duofiles.core.files.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SearchScreen(m: BrowserModel) {
    val panel = m.panels[m.active]
    val context = androidx.compose.ui.platform.LocalContext.current
    BackHandler { m.closeSearch() }
    val results by produceState(listOf<Entry>(), m.query, m.index, m.filter) {
        val query = m.query; val index = m.index; val type = m.filter
        value = withContext(Dispatchers.Default) { index.filter { matchesSearch(it.path.name, it.isDirectory, query, type) } }
    }
    fun reveal(e: Entry) {
        m.closeSearch(); m.open(panel, e.path.parent); panel.selected = setOf(e.path); m.action = null
    }
    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton({ m.closeSearch() }) { Text("←") }
            OutlinedTextField(m.query, { m.query = it }, Modifier.weight(1f), singleLine = true,
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), "Buscar") },
                trailingIcon = { if (m.query.isNotEmpty()) TextButton({ m.query = "" }) { Text("✕") } })
        }
        Row {
            TextButton({ m.search(panel.dir) }) { Text("En esta carpeta") }
            TextButton({ m.search(m.root) }) { Text("En todo el almacenamiento") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp)) {
            SearchFilter.entries.forEach { type ->
                FilterChip(m.filter == type, { m.filter = if (m.filter == type) null else type }, { Text(type.label) })
            }
        }
        Text((if (m.indexing) "Buscando… " else "") + if (m.query.isEmpty() && m.filter == null) "${m.index.size} elementos" else "${results.size} resultados",
            Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium)
        LazyColumn {
            items(results, key = { it.path.toString() }) { e ->
                Column(Modifier.fillMaxWidth().combinedClickable(
                    onClick = {
                        if (e.isDirectory) { m.closeSearch(); m.open(panel, e.path) }
                        else if (isBackupName(e.path.name)) { reveal(e); m.action = Action(Op.MENU, listOf(e.path), e.path.parent, m.panels[1 - m.active].dir) }
                        else if (kindOf(e.path) != null) m.viewing = e.path
                        else if (e.path.ext == "apk") openWith(context, e.path)
                        else reveal(e)
                    },
                    onLongClick = { reveal(e); m.action = Action(Op.MENU, listOf(e.path), e.path.parent, m.panels[1 - m.active].dir) },
                ).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Thumbnail(e)
                        Column(Modifier.weight(1f).padding(start = 8.dp)) {
                            Text(e.path.name)
                            Details(e)
                            Text(e.path.parent.toString(), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    TextButton({ reveal(e) }) { Text("Ir a la ubicación") }
                }
            }
        }
    }
}
