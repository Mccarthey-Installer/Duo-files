package app.duofiles.manager

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** Verde de todo lo que se marca. */
val SelectGreen = Color(0xFF2E9E4F)

@Composable
fun SelectCircle(picked: Boolean) =
    Box(Modifier.padding(6.dp).size(26.dp).clip(CircleShape)
        .background(if (picked) SelectGreen else Color(0x66000000)).border(2.dp, Color.White, CircleShape),
        Alignment.Center) { if (picked) Text("✓", color = Color.White) }

@Composable
fun BarAction(icon: Int, label: String, onClick: () -> Unit) =
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(painterResource(icon), null, Modifier.size(26.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }

/**
 * El único encabezado de selección (buscador, «Reciente», paneles y ZIP): «Cancelar» a la izquierda;
 * «Todo» y el conteo a la derecha. «Todo» marca todo y, si ya estaba todo, lo desmarca.
 */
@Composable
fun <T> SelectionHeader(selected: Set<T>, every: () -> Set<T>, count: Int = selected.size, note: String = "", set: (Set<T>) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ set(emptySet()) }) { Text("Cancelar") }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton({ val all = every(); set(if (selected.containsAll(all)) emptySet() else all) }) { Text("Todo") }
            Text("Se seleccionó $count$note", Modifier.weight(1f, fill = false).padding(end = 12.dp))
        }
    }
}
