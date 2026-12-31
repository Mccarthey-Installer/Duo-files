package app.duofiles.manager

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.widget.ImageView
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.duofiles.core.files.looksLikeText
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import app.duofiles.core.files.FileOps
import kotlinx.coroutines.delay
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun isVisual(p: Path) = kindOf(p) == Kind.IMAGE || p.ext in setOf("mp4", "mkv", "webm", "3gp", "mov")

@Composable
fun Viewer(path: Path, dark: Boolean, exportTo: Path? = null, close: () -> Unit) {
    val kind = remember(path) { kindOf(path) ?: if (looksLikeText(path)) Kind.TEXT else null }
    if (kind == Kind.TEXT) { Editor(path, dark, exportTo, close); return }
    BackHandler(onBack = close)
    if (isVisual(path)) { Gallery(path, close); return }
    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton(close) { Text("← Volver") }
            Text(path.name, Modifier.weight(1f).padding(top = 14.dp), maxLines = 1)
            val context = LocalContext.current
            TextButton({ share(context, listOf(path)) }) { Text("📤 Compartir") }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (kind) {
                Kind.PDF -> Pdf(path)
                Kind.MEDIA -> Video(path, true)
                else -> Text("Es un archivo binario: no se puede mostrar como texto.", Modifier.padding(16.dp))
            }
        }
    }
}

/** Desliza entre las imágenes y vídeos de la carpeta, en el mismo orden que el explorador. */
@Composable
private fun Gallery(start: Path, close: () -> Unit) {
    val files by produceState<List<Path>?>(null, start) {
        value = withContext(Dispatchers.IO) {
            runCatching { FileOps().list(start.parent).map { it.path }.filter { isVisual(it) } }
                .getOrDefault(listOf(start))
        }
    }
    val list = files ?: return
    val pager = rememberPagerState(list.indexOf(start).coerceAtLeast(0)) { list.size }
    var bar by remember { mutableStateOf(true) }
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            val file = list[page]
            if (kindOf(file) == Kind.IMAGE) Zoomable(file) { bar = !bar }
            else Video(file, pager.settledPage == page, endSpace = 88.dp)
        }
        if (bar) Row(Modifier.fillMaxWidth().background(Color(0x99000000))) {
            TextButton(close) { Text("← Volver", color = Color.White) }
            Text("${pager.currentPage + 1} / ${list.size}", Modifier.weight(1f).padding(14.dp), color = Color.White)
        }
        // Fijo sobre el paginador: no se mueve con el zoom ni el deslizamiento.
        FloatingActionButton(
            onClick = { share(context, listOf(list[pager.currentPage])) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = Color(0x99000000), contentColor = Color.White,
            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
        ) { Icon(painterResource(R.drawable.ic_share), "Compartir") }
    }
}

/** Pellizco y doble toque. Solo retiene el deslizamiento cuando hay zoom o dos dedos. */
@Composable
private fun Zoomable(path: Path, tap: () -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().clipToBounds()
        .pointerInput(Unit) {
            detectTapGestures(onTap = { tap() }, onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; offset = Offset.Zero })
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.size > 1 || scale > 1f) {
                        scale = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                        val x = size.width * (scale - 1f) / 2f
                        val y = size.height * (scale - 1f) / 2f
                        val moved = offset + event.calculatePan()
                        offset = Offset(moved.x.coerceIn(-x, x), moved.y.coerceIn(-y, y))
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
        }) { Picture(path) }
    }
}

@Composable
private fun Video(path: Path, current: Boolean, endSpace: Dp = 16.dp) {
    if (!current) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("▶", color = Color.Gray) }
        return
    }
    var player by remember { mutableStateOf<VideoView?>(null) }
    var duration by remember { mutableStateOf(0) }
    var position by remember { mutableStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        while (true) {
            player?.let { position = it.currentPosition; playing = it.isPlaying }
            delay(300)
        }
    }
    fun toggle() { player?.let { if (it.isPlaying) it.pause() else it.start() } }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            AndroidView({ context ->
                VideoView(context).apply {
                    setOnPreparedListener { duration = it.duration; start() }
                    setOnErrorListener { _, _, _ -> failed = true; true }
                    setVideoPath(path.toString())
                    player = this
                }
            }, onRelease = { it.stopPlayback(); player = null })
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { toggle() } })
            if (failed) Text("Este teléfono no puede reproducir el archivo", color = Color.White)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton({ toggle() }) { Text(if (playing) "⏸" else "▶", color = Color.White) }
            Slider(position.toFloat(), { position = it.toInt(); player?.seekTo(it.toInt()) },
                Modifier.weight(1f).padding(end = endSpace), valueRange = 0f..duration.coerceAtLeast(1).toFloat())
        }
    }
}

private fun loadImage(path: Path): Drawable? = if (Build.VERSION.SDK_INT >= 28)
    ImageDecoder.decodeDrawable(ImageDecoder.createSource(path.toFile())) { decoder, info, _ ->
        decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / 2048))
    }
else {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path.toString(), bounds)
    val o = BitmapFactory.Options().apply { inSampleSize = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 2048) }
    BitmapFactory.decodeFile(path.toString(), o)?.let { android.graphics.drawable.BitmapDrawable(null, it) }
}

@Composable
private fun Picture(path: Path) {
    val result by produceState<Result<Drawable?>?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { loadImage(path) } }
    }
    val image = result?.getOrNull()
    if (image != null) AndroidView({ ImageView(it) }, Modifier.fillMaxSize()) {
        it.setImageDrawable(image); (image as? Animatable)?.start()
    } else Text(if (result == null) "Cargando…" else "No se pudo mostrar la imagen")
}

@Composable
private fun Pdf(path: Path) {
    var page by remember { mutableStateOf(0) }
    var pages by remember { mutableStateOf(0) }
    val result by produceState<Result<Bitmap>?>(null, path, page) {
        value = withContext(Dispatchers.IO) { runCatching {
            ParcelFileDescriptor.open(path.toFile(), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    pages = pdf.pageCount
                    pdf.openPage(page).use { p ->
                        val bitmap = Bitmap.createBitmap(1440, 1440 * p.height / p.width, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    }
                }
            }
        } }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            val bitmap = result?.getOrNull()
            if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
            else Text(if (result == null) "Cargando…" else "No se pudo abrir el PDF")
        }
        Row {
            TextButton({ page-- }, enabled = page > 0) { Text("Anterior") }
            Text("${page + 1} / $pages", Modifier.padding(14.dp))
            TextButton({ page++ }, enabled = page + 1 < pages) { Text("Siguiente") }
        }
    }
}
