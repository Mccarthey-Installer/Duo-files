package app.duofiles.manager

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

private val thumbHeight = 56.dp

/** Barra que se puede tocar o arrastrar para llegar a cualquier punto de la lista. */
@Composable
fun FastScrollbar(state: LazyGridState, modifier: Modifier = Modifier) {
    // Solo aparece si el contenido no cabe en la pantalla.
    val needed by remember(state) {
        derivedStateOf { state.layoutInfo.totalItemsCount > state.layoutInfo.visibleItemsInfo.size }
    }
    if (!needed) return
    // Mientras se arrastra, el tirador sigue al dedo.
    var finger by remember(state) { mutableStateOf<Float?>(null) }
    val thumbPx = with(LocalDensity.current) { thumbHeight.toPx() }

    fun position(): Float {
        finger?.let { return it }
        val info = state.layoutInfo
        if (!state.canScrollForward) return 1f
        val rest = info.totalItemsCount - info.visibleItemsInfo.size
        return if (rest <= 0) 0f else (state.firstVisibleItemIndex.toFloat() / rest).coerceIn(0f, 1f)
    }
    fun moveTo(y: Float, height: Float) {
        val fraction = ((y - thumbPx / 2) / (height - thumbPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        finger = fraction
        val info = state.layoutInfo
        val total = info.totalItemsCount
        val rest = (total - info.visibleItemsInfo.size).coerceAtLeast(0)
        // Abajo del todo se pide el último, para que no quede nada sin ver.
        state.requestScrollToItem(if (fraction >= 1f) (total - 1).coerceAtLeast(0) else (fraction * rest).toInt())
    }

    BoxWithConstraints(modifier.width(28.dp).fillMaxHeight().pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            moveTo(down.position.y, size.height.toFloat())
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                    moveTo(change.position.y, size.height.toFloat())
                }
            } finally { finger = null }
        }
    }, Alignment.TopCenter) {
        val height = with(LocalDensity.current) { maxHeight.toPx() }
        val colors = MaterialTheme.colorScheme
        Box(Modifier.width(4.dp).fillMaxHeight().background(colors.surfaceVariant, RoundedCornerShape(2.dp)))
        Box(Modifier.offset { IntOffset(0, (position() * (height - thumbPx).coerceAtLeast(0f)).toInt()) }
            .width(10.dp).height(thumbHeight).background(colors.primary, RoundedCornerShape(5.dp)))
    }
}
