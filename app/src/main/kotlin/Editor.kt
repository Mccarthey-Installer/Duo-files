package app.duofiles.manager

import android.content.Context
import android.view.KeyEvent
import android.view.inputmethod.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.duofiles.core.files.*
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula
import java.nio.ByteBuffer
import java.nio.file.*

/** Enter (físico o en pantalla) vacía el documento si está todo seleccionado. */
class DuoEditor(context: Context) : CodeEditor(context) {
    init {
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }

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

@Composable
fun Editor(path: Path, dark: Boolean, exportTo: Path? = null, close: () -> Unit) {
    val context = LocalContext.current
    val loaded = remember(path) { runCatching { read(path) } }
    var saved by remember(path) { mutableStateOf(loaded.getOrDefault("")) }
    var leaving by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    val editor = remember(path) { DuoEditor(context).apply { setText(saved); isLineNumberEnabled = true; isWordwrap = true
        setTextSizePx(prefs.getFloat("textPx", 21f * context.resources.displayMetrics.scaledDensity)) } }
    DisposableEffect(editor) { onDispose { prefs.edit().putFloat("textPx", editor.textSizePx).apply(); editor.release() } }
    fun exit() { if (loaded.isSuccess && editor.text.toString() != saved) leaving = true else close() }
    BackHandler { exit() }

    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton({ exit() }) { Text("← Volver") }
            Text(path.fileName.toString(), Modifier.weight(1f).padding(top = 14.dp), maxLines = 1)
            if (loaded.isSuccess) {
                TextButton({ editor.selectAll() }) { Text("Todo") }
                TextButton({ editor.undo() }, Modifier.width(40.dp), contentPadding = PaddingValues(0.dp)) { Text("↶", fontSize = 26.sp) }
                TextButton({ editor.redo() }, Modifier.width(40.dp), contentPadding = PaddingValues(0.dp)) { Text("↷", fontSize = 26.sp) }
                TextButton({
                    val value = editor.text.toString()
                    val result = runCatching {
                        // Con exportTo se edita una copia temporal: el original queda intacto y no necesita .bak.
                        if (exportTo == null) saveWithBackup(path, value.toByteArray())
                        else { Files.write(path, value.toByteArray()); FileOps().copy(path, exportTo, Conflict.KEEP_BOTH); null }
                    }
                    if (result.isSuccess) saved = value
                    val done = if (exportTo != null) "Copia guardada en Descargas"
                        else (result.getOrNull() as? Path)?.let { "Guardado. Versión anterior en ${it.fileName}" } ?: "Guardado"
                    Toast.makeText(context, result.exceptionOrNull()?.message ?: done, Toast.LENGTH_SHORT).show()
                }) { Text("Guardar") }
            }
        }
        if (loaded.isSuccess) AndroidView({ editor }, Modifier.fillMaxSize(),
            update = { it.colorScheme = if (dark) SchemeDarcula() else EditorColorScheme() })
        else Text("No se pudo abrir: ${loaded.exceptionOrNull()?.message ?: "codificación no compatible"}")
    }
    if (leaving) Confirm("¿Salir sin guardar los cambios?", { leaving = false }, close)
}
