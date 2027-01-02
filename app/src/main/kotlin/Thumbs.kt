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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import app.duofiles.core.files.ThumbStore
import app.duofiles.core.files.usesDocIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private fun memory(part: Int) = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / part).toInt()) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
}
/** Miniaturas nítidas en memoria. */
private val cache = memory(5)
/** Copias pequeñas de todo lo ya visto: ocupan poco y se muestran al instante mientras vuelve la nítida. */
private val previews = memory(12)
private const val PREVIEW = 96
private var store: ThumbStore? = null
private val slots = Semaphore(3)
/** Leer lo ya guardado no espera detrás de las miniaturas nuevas. */
private val diskSlots = Semaphore(4)
private val videos = setOf("mp4", "mkv", "webm", "3gp", "mov")
private const val SIDE = 192
private val withoutArt = java.util.Collections.synchronizedSet(HashSet<String>())
/** Resultado de cargar: la imagen, o null si el archivo no tiene ninguna. */
private class Shot(val image: Bitmap?)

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

@Synchronized
private fun thumbStore(cacheDir: java.io.File) = store
    ?: ThumbStore(java.io.File(cacheDir, "thumbs").toPath(), 200L * 1024 * 1024).also { it.trim(); store = it }

/** Sin transparencia basta la mitad de memoria por píxel. */
private fun compact(bitmap: Bitmap): Bitmap =
    if (bitmap.hasAlpha() || bitmap.config == Bitmap.Config.RGB_565) bitmap
    else bitmap.copy(Bitmap.Config.RGB_565, false) ?: bitmap

private fun keepThumb(id: String, base: String, bitmap: Bitmap) {
    cache.put(id, bitmap)
    val scale = PREVIEW.toFloat() / maxOf(bitmap.width, bitmap.height, PREVIEW)
    previews.put(base, Bitmap.createScaledBitmap(bitmap,
        maxOf(1, (bitmap.width * scale).toInt()), maxOf(1, (bitmap.height * scale).toInt()), true))
}

private fun stored(store: ThumbStore, id: String): Bitmap? = store.read(id)?.let {
    BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
}

private fun save(store: ThumbStore, id: String, bitmap: Bitmap) {
    val bytes = java.io.ByteArrayOutputStream()
    bitmap.compress(if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 85, bytes)
    store.write(id, bytes.toByteArray())
}

/** Miniatura real de imágenes, vídeos, carátulas de música e iconos de APK; icono genérico para lo demás. */
@Composable
fun Thumbnail(entry: Entry, modifier: Modifier = Modifier.size(44.dp), side: Int = SIDE) {
    val app = entry.path.ext == "apk"
    val context = LocalContext.current
    val packages = context.packageManager
    val visual = !entry.isDirectory && (app || kindOf(entry.path) == Kind.IMAGE || entry.path.ext in videos || entry.path.ext in audioExtensions)
    val base = "${entry.path}|${entry.modified}|${entry.size}"
    val id = "$base|$side"
    // key(id): una celda reutilizada no debe enseñar la imagen del archivo anterior.
    val shot by key(id) {
        val ready = if (!visual) null else cache.get(id) ?: previews.get(base)
        produceState<Shot?>(ready?.let { Shot(it) }, id) {
            if (!visual || id in withoutArt) { value = Shot(null); return@produceState }
            cache.get(id)?.let { value = Shot(it); return@produceState }
            // Lo extraído de un comprimido (quizá con contraseña) es temporal: no se copia al disco.
            val disk = if (entry.path.startsWith(context.cacheDir.toPath())) null else thumbStore(context.cacheDir)
            val saved = disk?.let { store ->
                diskSlots.withPermit {
                    withContext(Dispatchers.IO) { runCatching { stored(store, id)?.also { keepThumb(id, base, it) } }.getOrNull() }
                }
            }
            if (saved != null) { value = Shot(saved); return@produceState }
            value = slots.withPermit {
                withContext(Dispatchers.IO) {
                    val made = runCatching { load(entry, side, packages)?.let { compact(it) } }
                    val bitmap = made.getOrNull()
                    if (bitmap != null) {
                        keepThumb(id, base, bitmap)
                        disk?.let { runCatching { save(it, id, bitmap) } }
                    } else if (made.exceptionOrNull() !is OutOfMemoryError) withoutArt.add(id)
                    // Si falló, se conserva la vista previa que ya hubiera.
                    Shot(bitmap ?: previews.get(base))
                }
            }
        }
    }
    Box(modifier, Alignment.Center) {
        val image = shot?.image
        if (image != null && app) {
            // El icono de una app se muestra entero, con su propia forma.
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (side > SIDE) 16.dp else 2.dp), contentScale = ContentScale.Fit)
        } else if (image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            if (entry.path.ext in videos) Text("▶", color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp)
        } else if (shot == null && visual) {
            // Primera carga: un recuadro liso, sin el icono genérico.
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
        } else if (!entry.isDirectory && entry.path.ext in setOf("zip", "rar"))
            Image(painterResource(R.drawable.ic_zip), "Comprimido", Modifier.size(if (side > SIDE) 72.dp else 40.dp))
        else if (!entry.isDirectory && usesDocIcon(entry.path.name))
            Image(painterResource(R.drawable.ic_doc), "Documento", Modifier.size(if (side > SIDE) 72.dp else 40.dp))
        else Text(icon(entry), fontSize = if (side > SIDE) 56.sp else 30.sp)
    }
}
