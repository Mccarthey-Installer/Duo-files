package app.duofiles.core.files

/** Un color escrito en el código (#rgb, #rgba, #rrggbb o #rrggbbaa). */
data class HexColor(val start: Int, val end: Int, val argb: Int)

private val HEX = Regex("#([0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{4}|[0-9a-fA-F]{3})(?![0-9a-zA-Z_-])")

fun hexColors(line: String): List<HexColor> = if (line.length > 20_000) emptyList() else HEX.findAll(line).map { m ->
    var digits = m.groupValues[1]
    if (digits.length < 6) digits = digits.map { "$it$it" }.joinToString("")
    val alpha = if (digits.length == 8) digits.substring(6).toInt(16) else 255
    HexColor(m.range.first, m.range.last + 1, (alpha shl 24) or digits.substring(0, 6).toInt(16))
}.toList()

/** Mezcla el color, con su transparencia, sobre el fondo del editor. */
fun flatten(argb: Int, background: Int): Int {
    val a = argb ushr 24
    fun mix(shift: Int) = (((argb shr shift and 255) * a + (background shr shift and 255) * (255 - a)) / 255) shl shift
    return (255 shl 24) or mix(16) or mix(8) or mix(0)
}

/** Blanco o negro, el que se lea mejor encima. */
fun textOn(color: Int): Int =
    if ((color shr 16 and 255) * 299 + (color shr 8 and 255) * 587 + (color and 255) * 114 > 140_000) 0xFF000000.toInt() else -1
