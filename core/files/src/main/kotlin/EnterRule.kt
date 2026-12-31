package app.duofiles.core.files

/** true solo si Enter llega con TODO el documento seleccionado. */
fun enterClearsDocument(enter: Boolean, selStart: Int, selEnd: Int, length: Int): Boolean =
    enter && length > 0 && minOf(selStart, selEnd) == 0 && maxOf(selStart, selEnd) == length
