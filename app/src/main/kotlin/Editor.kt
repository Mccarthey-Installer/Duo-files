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
import androidx.compose.ui.viewinterop.AndroidView
import app.duofiles.core.files.enterClearsDocument
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula
import java.nio.ByteBuffer
import java.nio.file.*

/** Enter (físico o en pantalla) vacía el documento si está todo seleccionado. */
class DuoEditor(context: Context) : CodeEditor(context) {
    private fun clearIfAll(): Boolean {
        val length = text.length
        if (!enterClearsDocument(true, cursor.left, cursor.right, length)) return false
        text.delete(0, length)
        return true
    }
    private fun isEnter(e: KeyEvent) = e.action == KeyEvent.ACTION_DOWN &&
        (e.keyCode == KeyEvent.KEYCODE_ENTER || e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        (isEnter(event) && clearIfAll()) || super.dispatchKeyEvent(event)

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : InputConnectionWrapper(base, true) {
            override fun commitText(value: CharSequence, position: Int): Boolean =
                (value.toString() == "\n" && clearIfAll()) || super.commitText(value, position)
            override fun sendKeyEvent(event: KeyEvent): Boolean =
                (isEnter(event) && clearIfAll()) || super.sendKeyEvent(event)
        }
    }
}

private fun read(path: Path): String {
    require(Files.size(path) <= 10L * 1024 * 1024) { "El archivo supera los 10 MB" }
    val value = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(path))).toString()
    require('\u0000' !in value) { "No es un archivo de texto" }
    return value
}

private fun save(path: Path, value: String) {
    val temp = Files.createTempFile(path.parent, ".duo-", ".tmp")
    try {
        Files.write(temp, value.toByteArray())
        Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally { Files.deleteIfExists(temp) }
}

@Composable
fun Editor(path: Path, dark: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val loaded = remember(path) { runCatching { read(path) } }
    var saved by remember(path) { mutableStateOf(loaded.getOrDefault("")) }
    var leaving by remember { mutableStateOf(false) }
    val editor = remember(path) { DuoEditor(context).apply { setText(saved); isLineNumberEnabled = true } }
    DisposableEffect(editor) { onDispose { editor.release() } }
    fun exit() { if (loaded.isSuccess && editor.text.toString() != saved) leaving = true else close() }
    BackHandler { exit() }

    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton({ exit() }) { Text("← Volver") }
            Text(path.fileName.toString(), Modifier.weight(1f).padding(top = 14.dp), maxLines = 1)
            if (loaded.isSuccess) {
                TextButton({ editor.selectAll() }) { Text("Todo") }
                TextButton({
                    val value = editor.text.toString()
                    val result = runCatching { save(path, value) }
                    if (result.isSuccess) saved = value
                    Toast.makeText(context, result.exceptionOrNull()?.message ?: "Guardado", Toast.LENGTH_SHORT).show()
                }) { Text("Guardar") }
            }
        }
        if (loaded.isSuccess) AndroidView({ editor }, Modifier.fillMaxSize(),
            update = { it.colorScheme = if (dark) SchemeDarcula() else EditorColorScheme() })
        else Text("No se pudo abrir: ${loaded.exceptionOrNull()?.message ?: "codificación no compatible"}")
    }
    if (leaving) Confirm("¿Salir sin guardar los cambios?", { leaving = false }, close)
}
