package app.duofiles.manager

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.first

/** Enfoca el campo y abre el teclado en cuanto su ventana está lista (también en diálogos). */
@Composable
fun autoKeyboard(enabled: Boolean = true, done: () -> Unit = {}): Modifier {
    val focus = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        if (enabled) {
            snapshotFlow { window.isWindowFocused }.first { it }
            focus.requestFocus()
            keyboard?.show()
            done()
        }
    }
    return Modifier.focusRequester(focus)
}
