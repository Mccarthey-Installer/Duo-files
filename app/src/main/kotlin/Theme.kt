package app.duofiles.manager

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Composable
fun DuoTheme(dark: Boolean, content: @Composable () -> Unit) {
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let {
            val bars = WindowCompat.getInsetsController(it, view)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) { Box(Modifier.safeDrawingPadding()) { content() } }
    }
}

@Composable
fun Confirm(text: String, close: () -> Unit, yes: () -> Unit) = AlertDialog(
    onDismissRequest = close, text = { Text(text) },
    dismissButton = { TextButton(close) { Text("Cancelar") } },
    confirmButton = { TextButton({ yes(); close() }) { Text("Aceptar") } })
