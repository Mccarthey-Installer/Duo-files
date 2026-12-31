@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.duofiles.manager

import androidx.activity.compose.BackHandler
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
    val results by produceState(listOf<Entry>(), m.query, m.index) {
        val query = m.query; val index = m.index
        value = withContext(Dispatchers.Default) { index.filter { matchesQuery(it.path.name, query) } }
    }
    fun reveal(e: Entry) {
        m.closeSearch(); m.open(panel, e.path.parent); panel.selected = setOf(e.path); m.action = null
    }
    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton({ m.closeSearch() }) { Text("←") }
            OutlinedTextField(m.query, { m.query = it }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Nombre o .apk") },
                trailingIcon = { if (m.query.isNotEmpty()) TextButton({ m.query = "" }) { Text("✕") } })
        }
        Row {
            TextButton({ m.search(panel.dir) }) { Text("En esta carpeta") }
            TextButton({ m.search(m.root) }) { Text("En todo el almacenamiento") }
        }
        Text((if (m.indexing) "Buscando… " else "") + if (m.query.isEmpty()) "${m.index.size} elementos" else "${results.size} resultados",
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
                    Text("${icon(e)} ${e.path.name}")
                    Text((if (e.isDirectory) "Carpeta · " else "Archivo · ") + e.path.parent, style = MaterialTheme.typography.labelSmall)
                    TextButton({ reveal(e) }) { Text("Ir a la ubicación") }
                }
            }
        }
    }
}
