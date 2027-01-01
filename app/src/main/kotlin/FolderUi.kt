package app.duofiles.manager

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.duofiles.core.files.Entry

/** Silueta de carpeta: pestaña a la izquierda y esquinas redondeadas. */
private val folderShape = GenericShape { s, _ ->
    val w = s.width; val h = s.height; val r = w * 0.08f; val top = h * 0.14f
    moveTo(0f, r); quadraticTo(0f, 0f, r, 0f); lineTo(w * 0.36f, 0f)
    cubicTo(w * 0.44f, 0f, w * 0.44f, top, w * 0.54f, top); lineTo(w - r, top)
    quadraticTo(w, top, w, top + r); lineTo(w, h - r); quadraticTo(w, h, w - r, h)
    lineTo(r, h); quadraticTo(0f, h, 0f, h - r); close()
}
private val shade = Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xCC000000))

@Composable
fun SelectCircle(picked: Boolean, modifier: Modifier = Modifier) =
    Box(modifier.padding(6.dp).size(24.dp).clip(CircleShape)
        .background(if (picked) Color.White else Color(0x55000000)).border(2.dp, Color.White, CircleShape),
        Alignment.Center) { if (picked) Text("✓", color = Color.Black) }

/** Carpeta con la portada de su contenido, nombre y cantidad encima. */
@Composable
fun FolderCard(cover: Entry, name: String, count: Int?, side: Int, picked: Boolean?, modifier: Modifier) =
    Box(modifier.aspectRatio(1.15f)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(Modifier.offset(maxWidth * 0.4f, maxHeight * 0.07f).size(maxWidth * 0.48f, maxHeight * 0.2f)
                .background(Color(0xFFDCD8EC), RoundedCornerShape(6.dp)))
        }
        Box(Modifier.fillMaxSize().clip(folderShape).border(1.dp, Color(0x55FFFFFF), folderShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)) {
            Thumbnail(cover, Modifier.fillMaxSize(), side)
            Box(Modifier.fillMaxSize().background(shade))
            Column(Modifier.align(Alignment.BottomCenter).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium)
                if (count != null) Text("$count", color = Color.LightGray, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (picked != null) SelectCircle(picked)
    }

/** Miniatura cuadrada con el nombre abreviado por el centro. */
@Composable
fun FileTile(entry: Entry, side: Int, picked: Boolean?, modifier: Modifier) =
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Thumbnail(entry, Modifier.fillMaxSize(), side)
        Box(Modifier.fillMaxSize().background(shade))
        val name = entry.path.name
        Text(if (name.length > 14) name.take(6) + "…" + name.takeLast(7) else name, Modifier.align(Alignment.BottomStart).padding(6.dp),
            color = Color.White, maxLines = 1, style = MaterialTheme.typography.labelMedium)
        if (picked != null) SelectCircle(picked)
    }

@Composable
fun BarAction(icon: Int?, glyph: String, label: String, onClick: () -> Unit) =
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(28.dp), Alignment.Center) {
            if (icon != null) Icon(androidx.compose.ui.res.painterResource(icon), null)
            else Text(glyph, style = MaterialTheme.typography.titleLarge)
        }
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
