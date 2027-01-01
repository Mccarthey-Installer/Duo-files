package app.duofiles.manager

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.duofiles.core.files.Entry
import app.duofiles.core.files.usesDocIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
}
private val slots = Semaphore(3)
private val videos = setOf("mp4", "mkv", "webm", "3gp", "mov")
private const val SIDE = 192
private val withoutArt = java.util.Collections.synchronizedSet(HashSet<String>())

/** Carátula guardada dentro del propio archivo de música (etiqueta ID3 y similares). */
fun albumArt(file: java.io.File, side: Int): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.path)
        retriever.embeddedPicture?.let { data ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply {
                inSampleSize = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / side)
            })
        }
    } catch (e: Exception) { null } finally { retriever.release() }
}

/** Recorta al centro en cuadrado, con «side» píxeles por lado como máximo. */
private fun square(source: Bitmap, side: Int): Bitmap {
    val crop = minOf(source.width, source.height)
    val scale = minOf(side, crop).toFloat() / crop
    return Bitmap.createBitmap(source, (source.width - crop) / 2, (source.height - crop) / 2, crop, crop,
        Matrix().apply { setScale(scale, scale) }, true)
}

/** Se decodifica según el lado corto, para que al recortar no haya que ampliar (se vería borroso). */
private fun picture(file: java.io.File, side: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= 28)
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val short = minOf(info.size.width, info.size.height)
            if (short > side) decoder.setTargetSize(
                (info.size.width.toLong() * side / short).toInt(), (info.size.height.toLong() * side / short).toInt())
        }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
        inSampleSize = maxOf(1, minOf(bounds.outWidth, bounds.outHeight) / side)
    })
}

/** Fotograma de la mitad del video, a resolución completa antes de reducirlo. */
private fun frame(file: java.io.File): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(file.path)
        val millis = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        retriever.getFrameAtTime(millis * 500)
    } finally { retriever.release() }
}

/** El icono que trae el propio APK, esté instalado o no. */
@Suppress("DEPRECATION")
private fun appIcon(packages: PackageManager, file: java.io.File, side: Int): Bitmap? {
    val app = packages.getPackageArchiveInfo(file.path, 0)?.applicationInfo ?: return null
    // Sin estas rutas Android buscaría los recursos fuera del APK y daría el icono genérico.
    app.sourceDir = file.path
    app.publicSourceDir = file.path
    val drawable = app.loadIcon(packages)
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, side, side)
    drawable.draw(Canvas(bitmap))
    return bitmap
}

private fun load(entry: Entry, side: Int, packages: PackageManager): Bitmap? {
    val file = entry.path.toFile()
    if (entry.path.ext == "apk") return appIcon(packages, file, side)
    val source = when (entry.path.ext) {
        in audioExtensions -> albumArt(file, side)
        in videos -> frame(file)
        else -> picture(file, side)
    }
    return source?.let { square(it, side) }
}

/** Miniatura real de imágenes, vídeos, carátulas de música e iconos de APK; icono genérico para lo demás. */
@Composable
fun Thumbnail(entry: Entry, modifier: Modifier = Modifier.size(44.dp), side: Int = SIDE) {
    val app = entry.path.ext == "apk"
    val packages = LocalContext.current.packageManager
    val visual = !entry.isDirectory && (app || kindOf(entry.path) == Kind.IMAGE || entry.path.ext in videos || entry.path.ext in audioExtensions)
    val key = "${entry.path}|${entry.modified}|${entry.size}|$side"
    val bitmap by produceState<Bitmap?>(cache.get(key), key) {
        value = cache.get(key)
        if (value == null && visual && key !in withoutArt) value = slots.withPermit {
            withContext(Dispatchers.IO) {
                runCatching { load(entry, side, packages) }.getOrNull().also { if (it == null) withoutArt.add(key) else cache.put(key, it) }
            }
        }
    }
    Box(modifier, Alignment.Center) {
        val image = bitmap
        if (image != null && app) {
            // El icono de una app se muestra entero, con su propia forma.
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (side > SIDE) 16.dp else 2.dp), contentScale = ContentScale.Fit)
        } else if (image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            if (entry.path.ext in videos) Text("▶", color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp)
        } else if (!entry.isDirectory && entry.path.ext in setOf("zip", "rar"))
            Image(painterResource(R.drawable.ic_zip), "Comprimido", Modifier.size(if (side > SIDE) 72.dp else 40.dp))
        else if (!entry.isDirectory && usesDocIcon(entry.path.name))
            Image(painterResource(R.drawable.ic_doc), "Documento", Modifier.size(if (side > SIDE) 72.dp else 40.dp))
        else Text(icon(entry), fontSize = if (side > SIDE) 56.sp else 30.sp)
    }
}
