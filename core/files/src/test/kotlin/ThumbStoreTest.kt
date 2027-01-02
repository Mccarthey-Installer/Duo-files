import app.duofiles.core.files.ThumbStore
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.attribute.FileTime
import org.junit.Assert.*
import org.junit.Test

class ThumbStoreTest {
    private val root = Files.createTempDirectory("thumbs")

    @Test fun loGuardadoSigueDisponibleAlVolverAAbrir() {
        ThumbStore(root, 1000).write("/a.jpg|1|2|540", byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), ThumbStore(root, 1000).read("/a.jpg|1|2|540"))
        // Si el archivo cambió (otra fecha), no se usa la miniatura vieja.
        assertNull(ThumbStore(root, 1000).read("/a.jpg|9|2|540"))
    }

    @Test fun alLlenarseBorraLaMenosUsada() {
        val store = ThumbStore(root, 25)
        fun age(key: String, millis: Long) {
            val before = Files.list(root).use { it.iterator().asSequence().toSet() }
            store.write(key, ByteArray(10))
            val file = Files.list(root).use { it.iterator().asSequence().toSet() } - before
            Files.setLastModifiedTime(file.single(), FileTime.fromMillis(millis))
        }
        age("vieja", 1000); age("media", 2000); age("nueva", 3000)
        store.trim()
        assertNull(store.read("vieja"))
        assertNotNull(store.read("media"))
        assertNotNull(store.read("nueva"))
    }

    /** La app tiene que usar el disco: solo con memoria las miniaturas se vuelven a cargar al desplazarse. */
    @Test fun lasMiniaturasDeLaAppSeGuardanEnDisco() {
        val thumbs = listOf("../../app/src/main/kotlin/Thumbs.kt", "app/src/main/kotlin/Thumbs.kt")
            .map { Paths.get(it) }.first { Files.exists(it) }
        val text = Files.readString(thumbs)
        assertTrue("ThumbStore" in text && ".read(" in text && ".write(" in text)
    }
}
