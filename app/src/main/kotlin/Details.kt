package app.duofiles.manager

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import app.duofiles.core.files.*
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Pesos de carpeta ya calculados. Al refrescar se recalculan, mostrando mientras el valor anterior. */
object FolderSizes {
    var generation by mutableStateOf(0)
        private set
    private val known = ConcurrentHashMap<String, Pair<Int, Long>>()
    private val slots = Semaphore(2)

    fun invalidate() { generation++ }
    fun last(path: String) = known[path]?.second

    suspend fun load(entry: Entry, wanted: Int): Long? {
        val key = entry.path.toString()
        known[key]?.let { if (it.first == wanted) return it.second }
        return slots.withPermit {
            withContext(Dispatchers.IO) {
                val size = runCatching { folderSize(entry.path) { !isActive } }.getOrNull()
                ensureActive()
                size?.also { known[key] = wanted to it }
            }
        }
    }
}

/** Fecha, hora y peso debajo del nombre, para archivos y carpetas. */
@Composable
fun Details(entry: Entry, tint: Color = Color.Unspecified) {
    val small = MaterialTheme.typography.labelSmall
    if (isBackupName(entry.path.name)) Text("Copia de seguridad", style = small, color = tint.takeOrElse { MaterialTheme.colorScheme.tertiary })
    val size = if (!entry.isDirectory) entry.size else {
        val path = entry.path.toString()
        val generation = FolderSizes.generation
        val folder by produceState(FolderSizes.last(path), path, generation) {
            value = FolderSizes.load(entry, generation) ?: value
        }
        folder
    }
    Text(detailLine(entry.modified, size), style = small, color = tint.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant })
}
