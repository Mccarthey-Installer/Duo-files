package app.duofiles.manager

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/** Tamaño de las listas de los paneles (1f = el de antes). Es el único número a tocar. */
private const val PANEL_SCALE = 0.82f

/** Achica en la misma proporción iconos, nombres, detalles y contadores de lo que envuelve. */
@Composable
fun Compact(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density * PANEL_SCALE, d.fontScale), content = content)
}
