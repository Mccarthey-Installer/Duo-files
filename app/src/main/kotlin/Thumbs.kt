package app.duofiles.manager

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.duofiles.core.files.Entry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val cache = object : LruCache<String, Bitmap>(32 * 1024) {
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

@Suppress("DEPRECATION")
private fun load(entry: Entry, side: Int): Bitmap? {
    val file = entry.path.toFile()
    if (entry.path.ext in audioExtensions) return albumArt(file, side)
    val video = entry.path.ext in videos
    if (Build.VERSION.SDK_INT >= 29)
        return if (video) ThumbnailUtils.createVideoThumbnail(file, Size(side, side), null)
        else ThumbnailUtils.createImageThumbnail(file, Size(side, side), null)
    if (video) return ThumbnailUtils.createVideoThumbnail(file.path, MediaStore.Images.Thumbnails.MINI_KIND)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
        inSampleSize = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / side)
    })
}

/** Miniatura real de imágenes, vídeos y carátulas de música; icono para lo demás. */
@Composable
fun Thumbnail(entry: Entry, modifier: Modifier = Modifier.size(44.dp), side: Int = SIDE) {
    val visual = !entry.isDirectory && (kindOf(entry.path) == Kind.IMAGE || entry.path.ext in videos || entry.path.ext in audioExtensions)
    val key = "${entry.path}|${entry.modified}|${entry.size}|$side"
    val bitmap by produceState<Bitmap?>(cache.get(key), key) {
        value = cache.get(key)
        if (value == null && visual && key !in withoutArt) value = slots.withPermit {
            withContext(Dispatchers.IO) {
                runCatching { load(entry, side) }.getOrNull().also { if (it == null) withoutArt.add(key) else cache.put(key, it) }
            }
        }
    }
    Box(modifier, Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            if (entry.path.ext in videos) Text("▶", color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp)
        } else if (!entry.isDirectory && entry.path.ext in setOf("zip", "rar"))
            Image(painterResource(R.drawable.ic_zip), "Comprimido", Modifier.size(if (side > SIDE) 72.dp else 40.dp))
        else Text(icon(entry), fontSize = if (side > SIDE) 56.sp else 30.sp)
    }
}
