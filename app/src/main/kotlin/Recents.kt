package app.duofiles.manager

import android.content.Context
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.duofiles.core.files.*
import java.nio.file.Path

/** Carpetas donde se guardan descargas: Android no avisa de lo que bajan otras apps. */
fun downloadLog(context: Context, root: Path) = DownloadLog(context.filesDir.toPath().resolve("downloads.tsv"), listOf(
    "Download", "Bluetooth", "Telegram", "snaptube", "SnapTube Video", "SnapTube Audio",
    "Pictures/Telegram", "Pictures/TikTok", "Movies/TikTok", "DCIM/TikTok", "Pictures/Instagram", "Movies/Instagram",
    "Android/media/com.whatsapp/WhatsApp/Media", "Android/media/com.whatsapp.w4b/WhatsApp Business/Media",
).map { root.resolve(it) })

/** Fecha en que Android registró cada archivo; se consulta solo si aparece alguno nuevo. */
fun mediaDates(context: Context): (Path) -> Long? {
    val dates by lazy {
        val map = HashMap<String, Long>()
        runCatching {
            context.contentResolver.query(MediaStore.Files.getContentUri("external"), arrayOf("_data", "date_added"), null, null, null)
                ?.use { c -> while (c.moveToNext()) c.getString(0)?.let { map[it] = c.getLong(1) * 1000 } }
        }
        map
    }
    return { path -> dates[path.toString()] }
}

/** Lo que estaba en el historial y ya no existe: se informa, sin accesos que fallen. */
@Composable
fun GoneList(list: List<Download>, modifier: Modifier, forget: () -> Unit) {
    LazyColumn(modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TextButton(forget) { Text("Quitar estos del historial") } }
        items(list) { d ->
            Column {
                Text(d.path.name)
                Text("Ya no está en ${d.path.parent} · ${sizeText(d.size)}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
