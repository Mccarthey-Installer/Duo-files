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
    Franja(move = { act(Op.MOVE) }, copy = { act(Op.COPY) }, share = send, delete = { act(Op.DELETE) },
        open = more, setOpen = { more = it }) {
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
                                val outside = m.searching
                                if (!Files.isDirectory(it)) m.openFile(context, it) { if (outside) m.openZipOutside(it) else m.openZip(panel, it) }
                                else if (outside) m.openFolderOutside(it) else m.open(panel, it)
                            }
                            MenuItem.EDIT -> one?.let { m.opened(panel, it.name); done(); m.viewing = it }
                            MenuItem.OPEN_WITH -> one?.let { openWith(context, it); done() }
                            MenuItem.DUPLICATE -> { done(); val copies = ArrayList<java.nio.file.Path>(); m.run(outputs = { copies }, work = { items.sumOf { treeBytes(it) } }) { items.forEach { item -> m.ops.copy(item, item.parent, Conflict.KEEP_BOTH)?.let { copies.add(it) } } } }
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

/** El dibujo de la franja; cada lugar decide qué hace cada botón. */
@Composable
fun Franja(move: () -> Unit, copy: () -> Unit, share: () -> Unit, delete: () -> Unit,
           open: Boolean, setOpen: (Boolean) -> Unit, menu: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(8.dp), RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            BarAction(R.drawable.ic_move, "Mover", move)
            BarAction(R.drawable.ic_copy, "Copiar", copy)
            BarAction(R.drawable.ic_share, "Compartir", share)
            BarAction(R.drawable.ic_delete, "Eliminar", delete)
            Box {
                BarAction(R.drawable.ic_more, "Más") { setOpen(true) }
                DropdownMenu(open, { setOpen(false) }, content = menu)
            }
        }
    }
}
