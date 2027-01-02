@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.duofiles.manager

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.duofiles.core.files.*
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Op { OPEN_WITH, NEW_FOLDER, COPY, MOVE, RENAME, ZIP, EXTRACT, DELETE, INFO, RESTORE }
data class Action(val op: Op, val items: List<Path>, val dir: Path)

val Panel.visibleSelection get() = entries.map { it.path }.filter { it in selected }
fun BrowserModel.actionFor(op: Op) = panels[active].let { Action(op, it.visibleSelection, it.dir) }

/** Las carpetas conservan su nombre entero ("v1.2"); a los archivos se les quita la extensión. */
private fun defaultZipName(items: List<Path>): String {
    val one = items.singleOrNull() ?: return "archivos.zip"
    val base = if (Files.isDirectory(one)) one.name else one.name.substringBeforeLast('.').ifEmpty { one.name }
    return "$base.zip"
}

/** La ruta real de cada elemento, numerada: pueden venir de carpetas distintas. */
private fun pathList(items: List<Path>) = items.withIndex().joinToString("\n\n") { "${it.index + 1}. ${it.value}" }

/** Qué quedó sin eliminar y por qué. */
@Composable
private fun DeleteResult(m: BrowserModel, report: DeleteReport) {
    val close = { m.deleteReport = null }
    AlertDialog(onDismissRequest = close,
        title = { Text("Quedaron ${report.pending.size} de ${report.total} sin eliminar") },
        text = {
            SelectionContainer {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    item { Text("Se eliminaron por completo ${report.total - report.pending.size}. Esto sigue en el teléfono:") }
                    items(report.failures) { Text("${it.path}\n→ ${it.reason}", Modifier.padding(top = 12.dp)) }
                }
            }
        },
        dismissButton = { TextButton({ close(); m.delete(report.pending) }, enabled = !m.busy) { Text("Reintentar") } },
        confirmButton = { TextButton(close) { Text("Cerrar") } })
}

@Composable
fun Actions(m: BrowserModel) {
    val context = LocalContext.current
    m.message?.let { AlertDialog(onDismissRequest = { m.message = null }, text = { Text(it) },
        confirmButton = { TextButton({ m.message = null }) { Text("Cerrar") } }) }
    m.deleteReport?.let { DeleteResult(m, it) }
    val a = m.action ?: return
    val close = { m.action = null }
    fun done() { m.panels[m.active].selected = emptySet(); close() }
    fun go(op: Op) { m.action = a.copy(op = op) }

    @Composable
    fun dialog(title: String, ok: String, enabled: Boolean, onOk: () -> Unit, body: @Composable ColumnScope.() -> Unit) =
        AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Column(Modifier.verticalScroll(rememberScrollState()), content = body) },
            dismissButton = { TextButton(close) { Text("Cancelar") } },
            confirmButton = { TextButton(onOk, enabled = enabled) { Text(ok) } })

    when (a.op) {
        Op.RESTORE -> {
            val backup = a.items[0]
            val original = originalName(backup.name)!!
            val exists = Files.exists(backup.resolveSibling(original))
            dialog("Restaurar original", if (exists) "Reemplazar" else "Restaurar", true, onOk = {
                done(); m.run(outputs = { listOf(backup.resolveSibling(original)) }, work = { treeBytes(backup) * 2 }) {
                    restoreBackup(backup, exists) { m.cancelled() }
                    m.message = "Se restauró “$original”. La copia de seguridad se conserva."
                }
            }) {
                Text(if (exists) "Ya existe “$original”. Se reemplazará por el contenido de “${backup.name}”; antes, lo que tiene ahora se guardará como otra copia .bak."
                    else "Se creará “$original” con el contenido de “${backup.name}”.")
            }
        }
        Op.OPEN_WITH -> { LaunchedEffect(a) { openWith(context, a.items[0]); close() } }
        Op.COPY, Op.MOVE -> {
            val move = a.op == Op.MOVE
            // En los paneles dobles va directo al otro; el buscador siempre deja elegir el destino.
            if (!m.onePanel) LaunchedEffect(a) { m.action = null; m.sendToOtherPanel(a.items, move) }
            else FolderPicker(m, a.dir, if (move) "Mover aquí" else "Copiar aquí", canPick = { to ->
                a.items.none { Files.isDirectory(it) && to.startsWith(it) } && !(move && a.items.all { it.parent == to })
            }, close) { to ->
                done()
                // Al terminar se va a la carpeta de destino, con lo llegado en verde.
                m.transfer(a.items, to, move) { m.reveal(to, it) }
            }
        }
        Op.RENAME -> {
            var name by remember { mutableStateOf(a.items[0].name) }
            dialog("Renombrar", "Aceptar", true, onOk = {
                done(); m.rename(a.items[0], name)
            }) {
                OutlinedTextField(name, { name = it }, singleLine = true)
            }
        }
        Op.NEW_FOLDER -> {
            var name by remember { mutableStateOf("") }
            val valid = validFileName(name)
            fun create(make: () -> Path) {
                var made: Path? = null
                // Solo si se creó: la lista baja hasta lo nuevo y lo muestra en verde.
                val panel = m.panels[m.active]
                done(); m.run(after = { made?.let { m.showCreated(panel, a.dir, it.name) } }, outputs = { listOfNotNull(made) }) { made = make() }
            }
            AlertDialog(onDismissRequest = close, title = { Text("Crear") },
                text = {
                    Column {
                        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().then(autoKeyboard()), singleLine = true,
                            isError = name.isNotEmpty() && !valid)
                        if (name.isNotEmpty() && !valid) Text("Ese nombre no es válido", color = MaterialTheme.colorScheme.error)
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(close) { Text("CANCELAR") }
                            Spacer(Modifier.weight(1f))
                            TextButton({ create { m.ops.createFile(a.dir, name) } }, enabled = valid) { Text("ARCHIVO") }
                            TextButton({ create { m.ops.createDir(a.dir, name) } }, enabled = valid) { Text("CARPETA") }
                        }
                    }
                },
                confirmButton = {})
        }
        // Lista perezosa: un solo texto con miles de rutas no cabe en pantalla y puede cerrar la app.
        Op.DELETE -> AlertDialog(onDismissRequest = close, title = { Text("¿Eliminar ${a.items.size} elemento(s)?") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    item { Text("No se puede deshacer.") }
                    itemsIndexed(a.items) { i, path -> Text("${i + 1}. $path", Modifier.padding(top = 12.dp)) }
                }
            },
            dismissButton = { TextButton(close) { Text("Cancelar") } },
            confirmButton = { TextButton({ done(); m.delete(a.items) }) { Text("Eliminar") } })
        Op.ZIP -> {
            var name by remember { mutableStateOf(defaultZipName(a.items)) }
            var protect by remember { mutableStateOf(false) }
            var password by remember { mutableStateOf("") }
            var confirmation by remember { mutableStateOf("") }
            var folder by remember { mutableStateOf(a.dir) }
            var picking by remember { mutableStateOf(false) }
            var replace by remember { mutableStateOf(false) }
            val full = if (name.endsWith(".zip", true)) name else "$name.zip"
            val nameError = when {
                !validFileName(name) -> "Android no admite estos signos: \\ / : * ? \" < > |"
                full.toByteArray().size > 250 -> "El nombre es demasiado largo"
                else -> null
            }
            val withFiles by produceState<Boolean?>(null, a) {
                value = withContext(Dispatchers.IO) { runCatching { hasFiles(a.items) }.getOrDefault(true) }
            }
            val passwordProblem = if (protect) passwordError(password, confirmation) else null
            val valid = nameError == null && (!protect || (withFiles == true && passwordProblem == null))
            val small = MaterialTheme.typography.bodySmall
            val error = MaterialTheme.colorScheme.error
            dialog("Comprimir en ZIP", if (replace) "Reemplazar" else "Comprimir", valid, onOk = {
                val output = folder.resolve(full)
                if (Files.exists(output) && !replace) replace = true
                else {
                    val overwrite = replace; val key = if (protect) password else ""
                    var made = false
                    // Solo si terminó bien: la lista baja hasta el ZIP y lo marca en verde, sin abrirlo.
                    done(); m.run(after = { if (made) m.showZip(output) }, outputs = { if (made) listOf(output) else emptyList() },
                        // Con clave se vuelve a leer todo para comprobarlo.
                        work = { a.items.sumOf { treeBytes(it) } * (if (key.isEmpty()) 1 else 2) }) {
                        compress(a.items, output, key, overwrite) { m.cancelled() }
                        made = true
                    }
                }
            }) {
                OutlinedTextField(name, { name = it.replace("\n", ""); replace = false }, Modifier.fillMaxWidth(),
                    label = { Text("Nombre") }, maxLines = 6, isError = nameError != null)
                if (nameError != null) Text(nameError, color = error, style = small)
                else Text("Archivo de salida: $full", style = small)
                TextButton({
                    // Doble panel: «cambiar» alterna con la carpeta del otro panel.
                    if (m.onePanel) { picking = true } else { folder = if (folder == a.dir) m.otherPanelFolder() ?: a.dir else a.dir; replace = false }
                }) { Text("Guardar en: $folder (cambiar)") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(protect, { protect = it; password = ""; confirmation = "" }, enabled = withFiles == true,
                        colors = CheckboxDefaults.colors(checkedColor = SelectGreen, checkmarkColor = Color.White))
                    Text("Proteger con contraseña")
                }
                if (withFiles == false) Text("No hay archivos que cifrar: las carpetas vacías no admiten contraseña.", style = small)
                if (protect) {
                    PasswordField(password, { password = it }, "Contraseña")
                    PasswordField(confirmation, { confirmation = it }, "Confirmar contraseña",
                        isError = confirmation.isNotEmpty() && password != confirmation)
                    if (passwordProblem != null) Text(passwordProblem, style = small,
                        color = if (confirmation.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else error)
                    Text("Cifrado AES-256. Los nombres de los archivos quedan visibles y la contraseña no se puede recuperar. " +
                        "El explorador de Windows no abre este cifrado; 7-Zip sí.", style = small)
                    if (password.any { it.code > 126 }) Text("Con tildes, ñ o emojis, otras aplicaciones podrían no abrirlo.", style = small)
                    if (password.length > 99) Text("Más de 99 caracteres: otras aplicaciones podrían no abrirlo.", style = small)
                }
                if (replace) Text("Ya existe un archivo con ese nombre. Si lo reemplazás, el anterior se guarda como .bak.", color = error)
                Text("\nSe van a comprimir (${a.items.size}):\n\n" + pathList(a.items), style = small)
            }
            if (picking) FolderPicker(m, folder, "Guardar aquí", { true }, { picking = false }) { folder = it; picking = false; replace = false }
        }
        Op.EXTRACT -> {
            var password by remember { mutableStateOf("") }
            var folder by remember { mutableStateOf(a.dir) }
            var picking by remember { mutableStateOf(false) }
            // null mientras se comprueba; la clave solo se pide si el ZIP la tiene.
            val locked by produceState<Boolean?>(null, a) {
                value = withContext(Dispatchers.IO) { a.items.any { runCatching { zipEncrypted(it) }.getOrDefault(false) } }
            }
            dialog("Extraer ZIP", "Extraer", locked == false || (locked == true && password.isNotEmpty()), onOk = {
                done(); val extracted = ArrayList<Path>()
                m.run(outputs = { extracted }, work = { a.items.sumOf { zipBytes(it) } }) { a.items.forEach { extracted.add(extract(it, folder, password) { m.cancelled() }) } }
            }) {
                if (locked == true) PasswordField(password, { password = it }, "Contraseña")
                TextButton({
                    if (m.onePanel) { picking = true } else { folder = if (folder == a.dir) m.otherPanelFolder() ?: a.dir else a.dir }
                }) { Text("Extraer en: $folder (cambiar)") }
                Text(pathList(a.items), style = MaterialTheme.typography.bodySmall)
            }
            if (picking) FolderPicker(m, folder, "Extraer aquí", { true }, { picking = false }) { folder = it; picking = false }
        }
        Op.INFO -> {
            val info by produceState("Calculando…", a) {
                value = withContext(Dispatchers.IO) { runCatching {
                    var files = 0; var bytes = 0L
                    val one = a.items.singleOrNull()
                    fun date(item: Path) = "Modificado: " + DateFormat.format("dd/MM/yyyy HH:mm", Files.getLastModifiedTime(item).toMillis())
                    val each = a.items.mapIndexed { i, item ->
                        var count = 0; var size = 0L
                        item.toFile().walk().filter { it.isFile }.forEach { count++; size += it.length() }
                        files += count; bytes += size
                        if (one != null) "" else "${i + 1}. $item\n" +
                            (if (Files.isDirectory(item)) "Archivos: $count\n" else "") +
                            "Tamaño: ${sizeText(size)}\n${date(item)}"
                    }
                    val total = "Archivos: $files\nTamaño: ${sizeText(bytes)}"
                    if (one != null) "$one\n\n$total\n${date(one)}"
                    else "${a.items.size} elementos\n$total\n\n" + each.joinToString("\n\n")
                }.getOrElse { "Error: ${it.message}" } }
            }
            // Se puede deslizar y mantener presionado para copiar una ruta.
            AlertDialog(onDismissRequest = close, title = { Text("Información") },
                text = { SelectionContainer { Text(info, Modifier.verticalScroll(rememberScrollState())) } },
                confirmButton = { TextButton(close) { Text("Cerrar") } })
        }
    }
}
