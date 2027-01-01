package app.duofiles.core.files

/** Qué hacer al tocar un archivo que no tiene visor propio ni es texto. */
private val zipBased = setOf("zip", "jar", "war", "aar", "apks", "apkm", "xapk", "cbz")
private val otherArchives = setOf("rar", "7z", "tar", "gz", "tgz", "bz2", "xz")

/** Se exploran por dentro sin extraer. */
fun isBrowsableArchive(name: String) = name.substringAfterLast('.', "").lowercase() in zipBased

/** Comprimidos que Dúo Files todavía no sabe leer. */
fun isUnsupportedArchive(name: String) = name.substringAfterLast('.', "").lowercase() in otherArchives

fun unopenableReason(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    val type = if (ext.isEmpty() || '.' !in name) "sin extensión" else ".$ext"
    return if (isUnsupportedArchive(name))
        "Dúo Files todavía no puede explorar archivos $type (solo ZIP y formatos basados en ZIP) y no hay otra aplicación instalada que lo abra."
    else "Dúo Files no tiene visor para archivos $type y no hay otra aplicación instalada que lo abra."
}
