package app.duofiles.manager

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.widget.ImageView
import android.widget.MediaController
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.duofiles.core.files.looksLikeText
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Viewer(path: Path, dark: Boolean, exportTo: Path? = null, close: () -> Unit) {
    val kind = remember(path) { kindOf(path) ?: if (looksLikeText(path)) Kind.TEXT else null }
    if (kind == Kind.TEXT) { Editor(path, dark, exportTo, close); return }
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize()) {
        Row {
            TextButton(close) { Text("← Volver") }
            Text(path.name, Modifier.weight(1f).padding(top = 14.dp), maxLines = 1)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (kind) {
                Kind.IMAGE -> Picture(path)
                Kind.PDF -> Pdf(path)
                Kind.MEDIA -> AndroidView({ context ->
                    VideoView(context).apply {
                        val controls = MediaController(context)
                        controls.setAnchorView(this)
                        setMediaController(controls)
                        setOnPreparedListener { start(); controls.show(0) }
                        setVideoPath(path.toString())
                    }
                }, Modifier.fillMaxSize(), onRelease = { it.stopPlayback() })
                else -> Text("Es un archivo binario: no se puede mostrar como texto.", Modifier.padding(16.dp))
            }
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
                        bitmap.eraseColor(Color.WHITE)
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
