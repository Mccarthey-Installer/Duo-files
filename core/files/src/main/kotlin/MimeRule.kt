package app.duofiles.core.files

/** Si un archivo de tipo [mime] sirve para una app que pide alguno de [wanted] («image/»+«*», «application/pdf»…). */
fun acceptsMime(mime: String, wanted: List<String>): Boolean = wanted.isEmpty() || wanted.any {
    it == "*/*" || it.equals(mime, true) || (it.endsWith("/*") && mime.startsWith(it.dropLast(1), true))
}
