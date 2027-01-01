package app.duofiles.core.files

import java.nio.file.Path

/** Copia o mueve y avisa el nombre final de cada elemento que de verdad llegó al destino. */
fun FileOps.transfer(sources: List<Path>, destDir: Path, move: Boolean, conflict: Conflict, arrived: (String) -> Unit) {
    for (source in sources) {
        val alreadyThere = move && source.parent.toRealPath() == destDir.toRealPath()
        val out = if (move) move(source, destDir, conflict) else copy(source, destDir, conflict)
        if (out != null && !alreadyThere) arrived(out.fileName.toString())
    }
}
