package app.duofiles.manager

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.duofiles.core.files.*
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Pesos y conteos de carpeta ya calculados. Al refrescar se recalculan, mostrando mientras el valor anterior. */
object FolderSizes {
    var generation by mutableStateOf(0)
        private set
    private val known = ConcurrentHashMap<String, Triple<Int, Long, Int>>() // gen, size, childCount
    private val slots = Semaphore(2)

    @Volatile var hideHidden = false
    fun invalidate() { generation++ }
    fun last(path: String) = known[path]?.second
    fun lastCount(path: String) = known[path]?.third

    suspend fun load(entry: Entry, wanted: Int): Long? {
        val key = entry.path.toString()
        known[key]?.let { if (it.first == wanted) return it.second }
        return slots.withPermit {
            withContext(Dispatchers.IO) {
                val size = runCatching { folderSize(entry.path) { !isActive } }.getOrNull()
                val count = runCatching { folderChildCount(entry.path, hideHidden) }.getOrDefault(0)
                ensureActive()
                size?.also { known[key] = Triple(wanted, it, count) }
            }
        }
    }

    suspend fun loadCount(entry: Entry, wanted: Int): Int? {
        val key = entry.path.toString()
        known[key]?.let { if (it.first == wanted) return it.third }
        return slots.withPermit {
            withContext(Dispatchers.IO) {
                val size = runCatching { folderSize(entry.path) { !isActive } }.getOrNull() ?: 0L
                val count = runCatching { folderChildCount(entry.path, hideHidden) }.getOrDefault(0)
                ensureActive()
                known[key] = Triple(wanted, size, count)
                count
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

/** Número de elementos directos de una carpeta, dentro de un círculo. */
@Composable
fun FolderChildCount(entry: Entry, withLabel: Boolean, tint: Color = Color.Unspecified) {
    if (!entry.isDirectory) return
    val path = entry.path.toString()
    val generation = FolderSizes.generation
    val count by produceState(FolderSizes.lastCount(path), path, generation) {
        value = FolderSizes.loadCount(entry, generation) ?: value
    }
    val number = count?.toString() ?: "…"
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .defaultMinSize(minWidth = 28.dp, minHeight = 28.dp)
            .clip(CircleShape)
            .background(colors.primaryContainer)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            number,
            style = MaterialTheme.typography.labelMedium,
            fontSize = 12.sp,
            color = colors.onPrimaryContainer
        )
    }
}
