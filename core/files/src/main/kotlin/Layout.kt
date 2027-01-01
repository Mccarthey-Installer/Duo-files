package app.duofiles.core.files

import java.nio.file.Path

data class FolderGroup(val dir: Path, val files: List<Entry>)

/** Agrupa por carpeta contenedora; primero lo más reciente, entre grupos y dentro de cada uno. */
fun groupByFolder(files: List<Entry>): List<FolderGroup> =
    files.groupBy { it.path.parent }
        .map { (dir, list) -> FolderGroup(dir, list.sortedByDescending { it.modified }) }
        .sortedByDescending { it.files.first().modified }

/** Cuánto ampliar una imagen ajustada a la pantalla para que la cubra sin franjas. */
fun fillScale(imageWidth: Int, imageHeight: Int, width: Int, height: Int): Float {
    if (imageWidth <= 0 || imageHeight <= 0 || width <= 0 || height <= 0) return 1f
    val x = width.toFloat() / imageWidth
    val y = height.toFloat() / imageHeight
    return maxOf(x, y) / minOf(x, y)
}
