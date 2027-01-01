package app.duofiles.manager

import android.content.Context
import android.content.Intent
import app.duofiles.core.files.*
import java.nio.file.Path

/** Abre con la aplicación predeterminada, sin forzar el selector. Si no se puede, dice por qué. */
private fun BrowserModel.openOutside(context: Context, file: Path) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(context, file), mime(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: android.content.ActivityNotFoundException) { message = unopenableReason(file.name) }
    catch (e: Exception) { message = "No se pudo abrir ${file.name}: ${e.message}" }
}

/**
 * Única regla de apertura para carpetas, buscador y ZIP. Los comprimidos explorables
 * se entregan a [archive]; lo demás va a su visor, al instalador o a otra aplicación.
 */
fun BrowserModel.openFile(context: Context, file: Path, archive: () -> Unit) {
    val name = file.name
    when {
        isBrowsableArchive(name) -> archive()
        kindOf(file) != null -> viewing = file
        file.ext == "apk" -> install(context, file).onFailure { message = "No se pudo instalar: ${it.message}" }
        !isUnsupportedArchive(name) && looksLikeText(file) -> viewing = file
        else -> openOutside(context, file)
    }
}
