package app.duofiles.manager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.view.KeyEvent
import android.view.inputmethod.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.duofiles.core.files.*
import io.github.rosemoe.sora.event.LongPressEvent
import io.github.rosemoe.sora.event.PublishSearchResultEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula
import java.nio.ByteBuffer
import java.nio.file.*

/** Enter (físico o en pantalla) vacía el documento si está todo seleccionado. */
class DuoEditor(context: Context) : CodeEditor(context) {
    init {
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        // El menú de cortar/copiar solo sale si el editor tiene el foco. Sobre una coincidencia
        // del buscador la librería no lo pide, así que se pide aquí al mantener presionado.
        subscribeEvent(LongPressEvent::class.java) { _, _ ->
            post {
                requestFocus()
                if (isTextSelected) getComponent(EditorTextActionWindow::class.java).displayWindow()
            }
        }
    }

    private var keepFocus = false

    /** Mueve la selección sin quitarle el foco (ni el teclado) al campo de búsqueda. */
    fun withoutFocus(block: () -> Unit) {
        keepFocus = true
        try { block() } finally { keepFocus = false }
    }

    override fun requestFocus(direction: Int, previouslyFocusedRect: Rect?): Boolean =
        !keepFocus && super.requestFocus(direction, previouslyFocusedRect)

    private fun allSelected(): Boolean {
        val last = text.lineCount - 1
        return text.length > 0 && cursor.leftLine == 0 && cursor.leftColumn == 0 &&
            cursor.rightLine == last && cursor.rightColumn == text.getColumnCount(last)
    }

    /** Un solo borrado, que se puede deshacer. */
    private fun clearIfAll(): Boolean {
        if (!allSelected()) return false
        val last = text.lineCount - 1
        text.delete(0, 0, last, text.getColumnCount(last))
        return true
    }
    private fun isEnter(code: Int) = code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        (event.action == KeyEvent.ACTION_DOWN && isEnter(event.keyCode) && clearIfAll()) || super.dispatchKeyEvent(event)

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : InputConnectionWrapper(base, true) {
            private fun isBreak(v: CharSequence) = v.toString().let { it == "\n" || it == "\r\n" }
            override fun commitText(value: CharSequence, position: Int): Boolean =
                (isBreak(value) && clearIfAll()) || super.commitText(value, position)
            override fun setComposingText(value: CharSequence, position: Int): Boolean =
                (isBreak(value) && clearIfAll()) || super.setComposingText(value, position)
        }
    }
}

private fun read(path: Path): String {
    require(Files.size(path) <= 10L * 1024 * 1024) { "El archivo supera los 10 MB" }
    val value = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(path))).toString()
    require('\u0000' !in value) { "No es un archivo de texto" }
    return value
}

/** Nombre completo en una sola línea; al tocarlo se copia. */
@Composable
fun FileTitle(name: String) {
    val context = LocalContext.current
    // Si no cabe se reduce la letra; con nombres larguísimos, además se desliza.
    var size by remember(name) { mutableStateOf(16f) }
    var slide by remember(name) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxWidth().clickable {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Nombre", name))
        Toast.makeText(context, "Nombre copiado", Toast.LENGTH_SHORT).show()
    }.padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(name, if (slide) Modifier.horizontalScroll(scroll) else Modifier, fontSize = size.sp,
            maxLines = 1, softWrap = false,
            onTextLayout = { if (it.didOverflowWidth) { if (size > 11f) size -= 1f else slide = true } })
    }
}

@Composable
fun Editor(path: Path, dark: Boolean, exportTo: Path? = null, zipOrigin: ZipEditOrigin? = null, close: () -> Unit) {
    val context = LocalContext.current
    val loaded = remember(path) { runCatching { read(path) } }
    var saved by remember(path) { mutableStateOf(loaded.getOrDefault("")) }
    var leaving by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    val editor = remember(path) { DuoEditor(context).apply { setText(saved); isLineNumberEnabled = true; isWordwrap = true
        setTextSizePx(prefs.getFloat("textPx", 21f * context.resources.displayMetrics.scaledDensity)) } }
    DisposableEffect(editor) { onDispose { prefs.edit().putFloat("textPx", editor.textSizePx).apply(); editor.release() } }
    fun exit() { if (loaded.isSuccess && editor.text.toString() != saved) leaving = true else close() }

    var searching by remember(path) { mutableStateOf(false) }
    var query by remember(path) { mutableStateOf("") }
    var count by remember(path) { mutableStateOf("") }
    /** Texto nuevo: al llegar los resultados se salta a la primera coincidencia. */
    val jump = remember(path) { booleanArrayOf(false) }
    fun updateCount() { count = matchLabel(editor.searcher.currentMatchedPositionIndex, editor.searcher.matchedPositionCount) }
    fun move(forward: Boolean) {
        if (!editor.searcher.hasQuery()) return
        editor.withoutFocus { if (forward) editor.searcher.gotoNext() else editor.searcher.gotoPrevious() }
        updateCount()
    }
    fun find(text: String) {
        query = text; count = ""
        if (text.isEmpty()) { editor.searcher.stopSearch(); return }
        // Se parte del inicio de lo marcado para que al seguir escribiendo no salte de coincidencia.
        editor.withoutFocus { editor.setSelection(editor.cursor.leftLine, editor.cursor.leftColumn) }
        jump[0] = true
        editor.searcher.search(text, EditorSearcher.SearchOptions(true, false))
    }
    fun searchMode(on: Boolean) {
        if (on) editor.clearFocus()
        if (!on) { editor.searcher.stopSearch(); query = ""; count = "" }
        searching = on
    }
    DisposableEffect(editor) {
        val receipt = editor.subscribeEvent(PublishSearchResultEvent::class.java) { _, _ ->
            // Un turno después, cuando el buscador ya da por terminados los resultados.
            editor.post {
                if (editor.searcher.hasQuery()) {
                    if (jump[0]) { jump[0] = false; editor.withoutFocus { editor.searcher.gotoNext() } }
                    updateCount()
                }
            }
        }
        onDispose { receipt.unsubscribe() }
    }
    BackHandler { if (searching) searchMode(false) else exit() }

    Column(Modifier.fillMaxSize()) {
        FileTitle(path.fileName.toString())
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ exit() }) { Text("← Volver") }
            Spacer(Modifier.weight(1f))
            if (loaded.isSuccess) {
                IconButton({ searchMode(!searching) }) { Icon(painterResource(R.drawable.ic_search), "Buscar en el archivo") }
                TextButton({ editor.undo() }, Modifier.width(40.dp), contentPadding = PaddingValues(0.dp)) { Text("↶", fontSize = 26.sp) }
                TextButton({ editor.redo() }, Modifier.width(40.dp), contentPadding = PaddingValues(0.dp)) { Text("↷", fontSize = 26.sp) }
                TextButton({
                    val value = editor.text.toString()
                    val bytes = value.toByteArray()
                    val result = runCatching {
                        when {
                            // Archivo normal: respaldo .bak y guarda en el mismo sitio.
                            zipOrigin == null && exportTo == null -> saveWithBackup(path, bytes)
                            // Extraído de un ZIP: actualiza el ZIP original (el anterior queda .zip.bak).
                            zipOrigin != null -> {
                                Files.write(path, bytes)
                                updateZipEntry(zipOrigin.zipFile, zipOrigin.entryPath, path, zipOrigin.password)
                            }
                            // Copia temporal sin origen de ZIP (p. ej. Incoming): exportar a Descargas.
                            else -> {
                                Files.write(path, bytes)
                                FileOps().copy(path, exportTo!!, Conflict.KEEP_BOTH)
                                null
                            }
                        }
                    }
                    if (result.isSuccess) saved = value
                    val bak = result.getOrNull() as? Path
                    val done = when {
                        zipOrigin != null -> when {
                            bak != null && isBackupName(bak.fileName.toString()) ->
                                "ZIP actualizado. Versión anterior en ${bak.fileName}"
                            else -> "ZIP actualizado"
                        }
                        exportTo != null -> "Copia guardada en Descargas"
                        bak != null -> "Guardado. Versión anterior en ${bak.fileName}"
                        else -> "Guardado"
                    }
                    Toast.makeText(context, result.exceptionOrNull()?.message ?: done, Toast.LENGTH_SHORT).show()
                }) { Text("Guardar") }
            }
        }
        if (searching) Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { find(it) }, Modifier.weight(1f).then(autoKeyboard()), singleLine = true,
                placeholder = { Text("Buscar en el archivo") },
                suffix = { Text(count, style = MaterialTheme.typography.labelMedium) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { move(true) }))
            TextButton({ move(false) }, Modifier.width(44.dp), contentPadding = PaddingValues(0.dp)) { Text("↑", fontSize = 22.sp) }
            TextButton({ move(true) }, Modifier.width(44.dp), contentPadding = PaddingValues(0.dp)) { Text("↓", fontSize = 22.sp) }
            TextButton({ searchMode(false) }, Modifier.width(44.dp), contentPadding = PaddingValues(0.dp)) { Text("✕") }
        }
        if (loaded.isSuccess) AndroidView({ editor }, Modifier.weight(1f).fillMaxWidth(),
            update = { it.colorScheme = if (dark) SchemeDarcula() else EditorColorScheme() })
        else Text("No se pudo abrir: ${loaded.exceptionOrNull()?.message ?: "codificación no compatible"}")
    }
    if (leaving) Confirm("¿Salir sin guardar los cambios?", { leaving = false }, close)
}
