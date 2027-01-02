package app.duofiles.manager

import android.content.Context
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
fun downloadLog(context: Context, root: Path, readOnly: Boolean = false) = DownloadLog(context.filesDir.toPath().resolve("downloads.tsv"), listOf(
    "Download", "Bluetooth", "Telegram", "snaptube", "SnapTube Video", "SnapTube Audio",
    "Documents", "DCIM", "Pictures", "Movies", "Music", "Recordings",
    "Android/media/com.whatsapp/WhatsApp", "Android/media/com.whatsapp.w4b/WhatsApp Business",
).map { root.resolve(it) }, readOnly)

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

/** Último cambio según el sistema de archivos, en tiempo universal. */
fun systemChange(path: Path): Long? = runCatching { android.system.Os.stat(path.toString()).st_ctime * 1000 }.getOrNull()

fun List<Download>.asEntries() = map { Entry(it.path, false, it.size, it.added) }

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

private val months = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

/** «1 ene 8:45 a.m.»; el año solo si no es el actual. */
private fun shortDate(millis: Long): String {
    val d = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val year = d.get(java.util.Calendar.YEAR)
    val past = if (year == java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)) "" else " $year"
    val hour = d.get(java.util.Calendar.HOUR).let { if (it == 0) 12 else it }
    val minute = d.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
    val half = if (d.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM) "a.m." else "p.m."
    return "${d.get(java.util.Calendar.DAY_OF_MONTH)} ${months[d.get(java.util.Calendar.MONTH)]}$past $hour:$minute $half"
}

/** Icono de la fila: el genérico y el de comprimido con el estilo de la referencia. */
@Composable
fun RecentIcon(e: Entry, size: Dp, side: Int) {
    val drawable = if (e.path.ext in setOf("zip", "rar")) R.drawable.ic_recent_zip
        else if (kindOf(e.path) == null && e.path.ext != "apk" && e.path.ext !in audioExtensions &&
            e.path.ext !in setOf("mp4", "mkv", "webm", "3gp", "mov")) R.drawable.ic_recent_file
        else null
    if (drawable != null) Image(painterResource(drawable), null, Modifier.size(size))
    else Thumbnail(e, Modifier.size(size), side)
}

/** Nombre arriba; fecha a la izquierda y peso a la derecha; línea separadora. */
@Composable
fun RecentText(e: Entry, detail: Boolean, modifier: Modifier) {
    val small = MaterialTheme.typography.bodySmall
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.padding(start = 14.dp)) {
        Text(e.path.name, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp), Arrangement.SpaceBetween) {
            Text(shortDate(e.modified), style = small, color = grey)
            Text(sizeText(e.size), style = small, color = grey, fontWeight = FontWeight.Bold)
        }
        if (detail) Text("${e.path.ext.uppercase().ifEmpty { "SIN EXTENSIÓN" }} · ${e.path.parent}", style = small, color = grey)
        HorizontalDivider()
    }
}
