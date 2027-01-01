package app.duofiles.manager

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
}
private val slots = Semaphore(3)
private val videos = setOf("mp4", "mkv", "webm", "3gp", "mov")
private const val SIDE = 192

@Suppress("DEPRECATION")
private fun load(entry: Entry): Bitmap? {
    val file = entry.path.toFile()
    val video = entry.path.ext in videos
    if (Build.VERSION.SDK_INT >= 29)
        return if (video) ThumbnailUtils.createVideoThumbnail(file, Size(SIDE, SIDE), null)
        else ThumbnailUtils.createImageThumbnail(file, Size(SIDE, SIDE), null)
    if (video) return ThumbnailUtils.createVideoThumbnail(file.path, MediaStore.Images.Thumbnails.MINI_KIND)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
        inSampleSize = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / SIDE)
    })
}

/** Miniatura real de imágenes y vídeos; icono grande para lo demás. */
@Composable
fun Thumbnail(entry: Entry) {
    val visual = !entry.isDirectory && (kindOf(entry.path) == Kind.IMAGE || entry.path.ext in videos)
    val key = "${entry.path}|${entry.modified}|${entry.size}"
    val bitmap by produceState<Bitmap?>(cache.get(key), key) {
        value = cache.get(key)
        if (value == null && visual) value = slots.withPermit {
            withContext(Dispatchers.IO) { runCatching { load(entry) }.getOrNull()?.also { cache.put(key, it) } }
        }
    }
    Box(Modifier.size(44.dp), Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            if (entry.path.ext in videos) Text("▶", color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp)
        } else if (!entry.isDirectory && entry.path.ext in setOf("zip", "rar"))
            Image(painterResource(R.drawable.ic_zip), "Comprimido", Modifier.size(40.dp))
        else Text(icon(entry), fontSize = 30.sp)
    }
}
