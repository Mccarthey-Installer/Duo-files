@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.duofiles.manager

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.duofiles.core.files.*
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Op { MENU, OPEN_WITH, NEW_FOLDER, COPY, MOVE, RENAME, ZIP, EXTRACT, DELETE, INFO }
data class Action(val op: Op, val items: List<Path>, val dir: Path, val other: Path)

val Panel.visibleSelection get() = entries.map { it.path }.filter { it in selected }
fun BrowserModel.actionFor(op: Op) = panels[active].let { Action(op, it.visibleSelection, it.dir, panels[1 - active].dir) }

@Composable
fun Actions(m: BrowserModel) {
    val context = LocalContext.current
    m.message?.let { AlertDialog(onDismissRequest = { m.message = null }, text = { Text(it) },
        confirmButton = { TextButton({ m.message = null }) { Text("Cerrar") } }) }
    val a = m.action ?: return
    val close = { m.action = null }
    fun done() { m.panels[m.active].selected = emptySet(); close() }
    fun go(op: Op) { m.action = a.copy(op = op) }

    @Composable
    fun dialog(title: String, ok: String, enabled: Boolean, onOk: () -> Unit, body: @Composable ColumnScope.() -> Unit) =
        AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Column(content = body) },
            dismissButton = { TextButton(close) { Text("Cancelar") } },
            confirmButton = { TextButton(onOk, enabled = enabled) { Text(ok) } })

    when (a.op) {
        Op.MENU -> ModalBottomSheet(onDismissRequest = close) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                val one = a.items.singleOrNull()
                val folder = one != null && Files.isDirectory(one)
                @Composable
                fun row(label: String, run: () -> Unit) =
                    Text(label, Modifier.fillMaxWidth().clickable(onClick = run).padding(horizontal = 24.dp, vertical = 13.dp))
                Text(one?.name ?: "${a.items.size} elementos", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleMedium)
                if (one != null) row("📂  Abrir") {
                    if (folder) { done(); m.open(m.panels[m.active], one) }
                    else if (one.ext == "zip") go(Op.EXTRACT)
                    else if (kindOf(one) != null || (one.ext != "apk" && looksLikeText(one))) { done(); m.viewing = one }
                    else { openWith(context, one); done() }
                }
                if (one != null && !folder) {
                    row("↗️  Abrir con…") { openWith(context, one); done() }
                    if (kindOf(one) == Kind.TEXT || (kindOf(one) == null && looksLikeText(one))) row("✏️  Editar") { done(); m.viewing = one }
                }
                if (a.items.all { it.ext == "zip" }) row("📦  Extraer") { go(Op.EXTRACT) }
                row("📋  Copiar al otro panel") { go(Op.COPY) }
                row("➡️  Mover al otro panel") { go(Op.MOVE) }
                if (one != null) row("🔤  Renombrar") { go(Op.RENAME) }
                row("🧬  Duplicar") { done(); m.run { a.items.forEach { m.ops.copy(it, it.parent, Conflict.KEEP_BOTH) } } }
                row("🗜️  Comprimir en ZIP") { go(Op.ZIP) }
                if (a.items.none { Files.isDirectory(it) }) row("📤  Compartir") { share(context, a.items); done() }
                row("ℹ️  Información") { go(Op.INFO) }
                row("🗑️  Eliminar") { go(Op.DELETE) }
                row("☑️  Seleccionar varios", close)
            }
        }
        Op.OPEN_WITH -> { LaunchedEffect(a) { openWith(context, a.items[0]); close() } }
        Op.COPY, Op.MOVE -> {
            fun transfer(c: Conflict) {
                done()
                m.run { a.items.forEach { if (a.op == Op.MOVE) m.ops.move(it, a.other, c) else m.ops.copy(it, a.other, c) } }
            }
            AlertDialog(onDismissRequest = close,
                title = { Text(if (a.op == Op.MOVE) "Mover al otro panel" else "Copiar al otro panel") },
                text = { Text("Destino: ${a.other}\n\nSi ya existe un nombre:") },
                confirmButton = { Column {
                    TextButton({ transfer(Conflict.KEEP_BOTH) }) { Text("Conservar ambos") }
                    TextButton({ transfer(Conflict.SKIP) }) { Text("Omitir") }
                    TextButton({ transfer(Conflict.REPLACE) }) { Text("Reemplazar") }
                    TextButton(close) { Text("Cancelar") }
                } })
        }
        Op.NEW_FOLDER, Op.RENAME -> {
            var name by remember { mutableStateOf(a.items.firstOrNull()?.name ?: "") }
            dialog(if (a.op == Op.RENAME) "Renombrar" else "Nueva carpeta", "Aceptar", true, onOk = {
                done(); m.run { if (a.op == Op.RENAME) m.ops.rename(a.items[0], name) else m.ops.createDir(a.dir, name) }
            }) { OutlinedTextField(name, { name = it }, singleLine = true) }
        }
        Op.DELETE -> dialog("¿Eliminar ${a.items.size} elemento(s)?", "Eliminar", true, onOk = {
            done(); m.run { a.items.forEach { m.ops.delete(it) } }
        }) { Text(a.items.take(5).joinToString("\n") { it.name } + "\n\nNo se puede deshacer.") }
        Op.ZIP -> {
            var name by remember { mutableStateOf((a.items.singleOrNull()?.name?.substringBeforeLast('.') ?: "archivos") + ".zip") }
            var password by remember { mutableStateOf("") }
            var toOther by remember { mutableStateOf(false) }
            var replace by remember { mutableStateOf(false) }
            val folder = if (toOther) a.other else a.dir
            val valid = validZipPassword(password) && validFileName(name)
            dialog("Comprimir en ZIP", if (replace) "Reemplazar" else "Comprimir", valid, onOk = {
                val full = if (name.endsWith(".zip", true)) name else "$name.zip"
                val output = folder.resolve(full)
                if (Files.exists(output) && !replace) replace = true
                else { val overwrite = replace; done(); m.run { compress(a.items, output, password, overwrite) { m.cancelled() } } }
            }) {
                OutlinedTextField(name, { name = it; replace = false }, label = { Text("Nombre") }, singleLine = true,
                    isError = !validFileName(name), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
                if (!validFileName(name)) Text("Android no admite estos signos: \\ / : * ? \" < > |",
                    style = MaterialTheme.typography.labelSmall)
                OutlinedTextField(password, { password = it }, label = { Text("Clave opcional (2 a 32 caracteres)") }, singleLine = true,
                    isError = !validZipPassword(password), visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
                if (password.isNotEmpty()) Text("Las claves cortas son fáciles de adivinar. Si la olvidás, no se puede recuperar.",
                    style = MaterialTheme.typography.labelSmall)
                TextButton({ toOther = !toOther; replace = false }) { Text("Guardar en: $folder (cambiar)") }
                if (replace) Text("Ya existe un archivo con ese nombre.", color = MaterialTheme.colorScheme.error)
            }
        }
        Op.EXTRACT -> {
            var password by remember { mutableStateOf("") }
            var toOther by remember { mutableStateOf(false) }
            val folder = if (toOther) a.other else a.dir
            dialog("Extraer ZIP", "Extraer", true, onOk = {
                done(); m.run { a.items.forEach { extract(it, folder, password) { m.cancelled() } } }
            }) {
                OutlinedTextField(password, { password = it }, label = { Text("Clave (si tiene)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                TextButton({ toOther = !toOther }) { Text("Extraer en: $folder (cambiar)") }
            }
        }
        Op.INFO -> {
            val info by produceState("Calculando…", a) {
                value = withContext(Dispatchers.IO) { runCatching {
                    var files = 0; var bytes = 0L
                    a.items.forEach { item -> item.toFile().walk().filter { it.isFile }.forEach { files++; bytes += it.length() } }
                    val one = a.items.singleOrNull()
                    val date = one?.let { "\nModificado: " + DateFormat.format("dd/MM/yyyy HH:mm", Files.getLastModifiedTime(it).toMillis()) } ?: ""
                    "${one?.toString() ?: "${a.items.size} elementos en ${a.dir}"}\n\nArchivos: $files\nTamaño: ${sizeText(bytes)}$date"
                }.getOrElse { "Error: ${it.message}" } }
            }
            AlertDialog(onDismissRequest = close, title = { Text("Información") }, text = { Text(info) },
                confirmButton = { TextButton(close) { Text("Cerrar") } })
        }
    }
}
