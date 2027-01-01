package app.duofiles.manager

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** El visor lo activa para dibujar en toda la pantalla, sin márgenes. */
val LocalFullscreen = staticCompositionLocalOf { mutableStateOf(false) }

@Composable
fun DuoTheme(dark: Boolean, content: @Composable () -> Unit) {
    val view = LocalView.current
    val full = remember { mutableStateOf(false) }
    SideEffect {
        (view.context as? Activity)?.window?.let {
            val bars = WindowCompat.getInsetsController(it, view)
            bars.isAppearanceLightStatusBars = !dark && !full.value
            bars.isAppearanceLightNavigationBars = !dark && !full.value
        }
    }
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        CompositionLocalProvider(LocalFullscreen provides full) {
            Surface(Modifier.fillMaxSize()) {
                Box(if (full.value) Modifier else Modifier.safeDrawingPadding()) { content() }
            }
        }
    }
}

@Composable
fun Confirm(text: String, close: () -> Unit, yes: () -> Unit) = AlertDialog(
    onDismissRequest = close, text = { Text(text) },
    dismissButton = { TextButton(close) { Text("Cancelar") } },
    confirmButton = { TextButton({ yes(); close() }) { Text("Aceptar") } })
