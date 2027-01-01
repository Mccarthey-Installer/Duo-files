package app.duofiles.manager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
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
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula
import org.eclipse.tm4e.core.registry.IThemeSource
import java.nio.ByteBuffer
import java.nio.file.*

/** Extensión → scope TextMate. */
private fun scopeFor(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
    "html", "htm", "xhtml" -> "text.html.basic"
    "css" -> "source.css"
    "js", "mjs", "cjs" -> "source.js"
    "json", "jsonc" -> "source.json"
    "xml", "xsl", "svg" -> "text.xml"
    "kt", "kts" -> "source.kotlin"
    "java" -> "source.java"
    "py" -> "source.python"
    "md", "markdown" -> "text.html.markdown"
    "sh", "bash" -> "source.shell"
    else -> null
}

@Volatile private var textMateReady = false
@Volatile private var textMateError: String? = null

/** Carga gramáticas y temas una sola vez (como en el demo de Sora). */
private fun ensureTextMate(context: Context) {
    if (textMateReady) return
    synchronized(GrammarRegistry.getInstance()) {
        if (textMateReady) return
        try {
            FileProviderRegistry.getInstance().addFileProvider(
                AssetsFileResolver(context.applicationContext.assets)
            )
            val themeRegistry = ThemeRegistry.getInstance()
            for (name in arrayOf("darcula", "mtlight", "quietlight", "ayu-dark", "solarized_dark")) {
                val path = "textmate/$name.json"
                val stream = FileProviderRegistry.getInstance().tryGetInputStream(path)
                    ?: throw IllegalStateException("No se encontró el tema $path")
                val model = ThemeModel(IThemeSource.fromInputStream(stream, path, null), name)
                if (name != "quietlight" && name != "mtlight") model.isDark = true
                themeRegistry.loadTheme(model)
            }
            themeRegistry.setTheme("mtlight")
            GrammarRegistry.getInstance().loadGrammars("textmate/languages.json")
            textMateReady = true
            textMateError = null
        } catch (e: Throwable) {
            textMateError = e.message ?: e.toString()
            textMateReady = false
        }
    }
}

/** Enter (físico o en pantalla) vacía el documento si está todo seleccionado. */
class DuoEditor(context: Context) : CodeEditor(context) {
    /** Pintar cada color del código con su propio color, como MT Manager. */
    var swatches = false
    private val swatchPaint = Paint()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!swatches || searcher.hasQuery()) return
        // Sora desplaza el lienzo al hacer scroll: se compensa igual que hace su propio dibujo,
        // y se recorta para que nada salga del editor.
        val state = canvas.save()
        try {
            canvas.translate(offsetX.toFloat(), offsetY.toFloat())
            canvas.clipRect(measureTextRegionOffset(), 0f, width.toFloat(), height.toFloat())
            drawSwatches(canvas)
        } catch (e: Exception) {
            swatches = false
        } finally {
            canvas.restoreToCount(state)
        }
    }

    private fun drawSwatches(canvas: Canvas) {
        val paint = textPaint
        val originalColor = paint.color
        val height = rowHeight.toFloat()
        val baseline = getRowBaseline(0) - height
        val left = measureTextRegionOffset()
        val background = colorScheme.getColor(EditorColorScheme.WHOLE_BACKGROUND)
        for (line in firstVisibleLine..minOf(lastVisibleLine, text.lineCount - 1)) {
            val value = text.getLineString(line)
            for (color in hexColors(value)) {
                // Con texto marcado encima se deja ver la selección.
                if (cursor.isSelected) {
                    val start = text.getCharIndex(line, color.start)
                    if (start < cursor.right && start + (color.end - color.start) > cursor.left) continue
                }
                val fill = flatten(color.argb, background)
                swatchPaint.color = fill
                for (column in color.start until color.end) {
                    val x = getCharOffsetX(line, column)
                    val y = getCharOffsetY(line, column)
                    val glyph = value.substring(column, column + 1)
                    val width = paint.measureText(glyph)
                    if (x < left - 1 || y < 0 || y - height > this.height.toFloat()) continue
                    canvas.drawRect(x, y - height, x + width, y, swatchPaint)
                    paint.color = textOn(fill)
                    canvas.drawText(glyph, x, y + baseline, paint)
                    if (!cursor.isSelected && cursor.leftLine == line && cursor.leftColumn == column)
                        canvas.drawRect(x, y - height, x + 3f, y, paint)
                }
            }
        }
        paint.color = originalColor
    }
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
    val editor = remember(path) {
        DuoEditor(context).apply {
            setText(saved)
            isLineNumberEnabled = true
            isWordwrap = true
            setTextSizePx(prefs.getFloat("textPx", 21f * context.resources.displayMetrics.scaledDensity))
            // Resaltado de sintaxis según la extensión (HTML, CSS, JS, JSON, XML, Kotlin…).
            ensureTextMate(context)
            val scope = scopeFor(path.fileName.toString())
            if (scope != null && textMateReady) {
                runCatching {
                    ThemeRegistry.getInstance().setTheme(if (dark) "darcula" else "mtlight")
                    colorScheme = TextMateColorScheme.create(ThemeRegistry.getInstance())
                    setEditorLanguage(TextMateLanguage.create(scope, true))
                    swatches = scope != "source.shell" && scope != "text.html.markdown"
                    if (!dark) {
                        colorScheme.setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, 0xFFFFFFFF.toInt())
                        colorScheme.setColor(EditorColorScheme.LINE_NUMBER, 0xFF999999.toInt())
                        colorScheme.setColor(EditorColorScheme.LINE_DIVIDER, 0xFFDDDDDD.toInt())
                        colorScheme.setColor(EditorColorScheme.CURRENT_LINE, 0xFFFFFAE3.toInt())
                    }
                }.onFailure {
                    // Un fallo de los colores no debe impedir abrir el archivo.
                    textMateError = it.message ?: it.toString()
                    swatches = false
                    colorScheme = if (dark) SchemeDarcula() else EditorColorScheme()
                    setEditorLanguage(null)
                }
            }
        }
    }
    LaunchedEffect(path) {
        if (scopeFor(path.fileName.toString()) != null && textMateError != null) {
            Toast.makeText(context, "Resaltado no disponible: $textMateError", Toast.LENGTH_LONG).show()
        }
    }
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
            update = { ed ->
                val scope = scopeFor(path.fileName.toString())
                if (scope != null && textMateReady) {
                    val wanted = if (dark) "darcula" else "mtlight"
                    runCatching {
                        ThemeRegistry.getInstance().setTheme(wanted)
                        if (textMateError == null && ed.colorScheme !is TextMateColorScheme) {
                            ed.colorScheme = TextMateColorScheme.create(ThemeRegistry.getInstance())
                        }
                    }
                    ed.invalidate()
                } else if (scope == null) {
                    ed.colorScheme = if (dark) SchemeDarcula() else EditorColorScheme()
                }
            })
        else Text("No se pudo abrir: ${loaded.exceptionOrNull()?.message ?: "codificación no compatible"}")
        // Barra de símbolos, solo en archivos de código.
        if (loaded.isSuccess && scopeFor(path.fileName.toString()) != null)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                for (symbol in listOf("→", "/", "+", "-", "*", "=", "<", ">", "{", "}", "(", ")", ";", "\"", "$")) {
                    val typed = if (symbol == "→") "\t" else symbol
                    TextButton({ editor.insertText(typed, typed.length) }, Modifier.width(52.dp), contentPadding = PaddingValues(0.dp)) {
                        Text(symbol, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
    }
    if (leaving) Confirm("¿Salir sin guardar los cambios?", { leaving = false }, close)
}
