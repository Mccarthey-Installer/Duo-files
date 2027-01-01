package app.duofiles.manager

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.duofiles.core.files.*
import java.nio.file.Files
import java.nio.file.Path

private val onBar = setOf(MenuItem.SHARE, MenuItem.DELETE, MenuItem.MOVE, MenuItem.COPY, MenuItem.SELECT_MORE)

/** La única franja de acciones de la app: paneles, buscador y «Reciente». */
@Composable
fun ActionBar(m: BrowserModel, selection: () -> List<Path>, act: (Op) -> Unit, send: () -> Unit) {
    var more by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Surface(Modifier.fillMaxWidth().padding(8.dp), RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            BarAction(R.drawable.ic_move, "Mover") { act(Op.MOVE) }
            BarAction(R.drawable.ic_copy, "Copiar") { act(Op.COPY) }
            BarAction(R.drawable.ic_share, "Compartir") { send() }
            BarAction(R.drawable.ic_delete, "Eliminar") { act(Op.DELETE) }
            Box {
                BarAction(R.drawable.ic_more, "Más") { more = true }
                DropdownMenu(more, { more = false }) {
                    val items = selection()
                    val one = items.singleOrNull()
                    val targets = items.map {
                        val dir = Files.isDirectory(it)
                        val editable = one != null && !dir && !isBackupName(it.name) &&
                            (kindOf(it) == Kind.TEXT || (kindOf(it) == null && looksLikeText(it)))
                        MenuTarget(it.name, dir, editable)
                    }
                    fun done() { m.panels[m.active].selected = emptySet() }
                    fun choose(item: MenuItem) {
                        val panel = m.panels[m.active]
                        when (item) {
                            MenuItem.OPEN -> one?.let {
                                m.opened(panel, it.name); done()
                                if (Files.isDirectory(it)) m.open(panel, it) else m.openFile(context, it) { m.openZip(panel, it) }
                            }
                            MenuItem.EDIT -> one?.let { m.opened(panel, it.name); done(); m.viewing = it }
                            MenuItem.OPEN_WITH -> one?.let { openWith(context, it); done() }
                            MenuItem.DUPLICATE -> { done(); val copies = ArrayList<java.nio.file.Path>(); m.run(outputs = { copies }) { items.forEach { item -> m.ops.copy(item, item.parent, Conflict.KEEP_BOTH)?.let { copies.add(it) } } } }
                            MenuItem.COMPRESS -> act(Op.ZIP)
                            MenuItem.RENAME -> act(Op.RENAME)
                            MenuItem.INFO -> act(Op.INFO)
                            MenuItem.RESTORE -> act(Op.RESTORE)
                            MenuItem.EXTRACT -> act(Op.EXTRACT)
                            MenuItem.SHARE, MenuItem.DELETE, MenuItem.MOVE, MenuItem.COPY, MenuItem.SELECT_MORE -> {}
                        }
                    }
                    menuFor(targets).filterNot { it in onBar }.forEach { item ->
                        DropdownMenuItem(text = { Text(item.label) }, onClick = { more = false; choose(item) })
                    }
                    DropdownMenuItem(text = { Text("Copiar al portapapeles") }, onClick = { more = false; copyToClipboard(context, items) })
                }
            }
        }
    }
}
