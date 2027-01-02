import app.duofiles.core.files.acceptsMime
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test

class MimeRuleTest {
    @Test fun seOfreceSoloElTipoPedido() {
        assertTrue(acceptsMime("image/jpeg", listOf("image/*")))
        assertFalse(acceptsMime("video/mp4", listOf("image/*")))
        assertTrue(acceptsMime("video/mp4", listOf("image/*", "video/*")))
        assertTrue(acceptsMime("application/pdf", listOf("application/pdf")))
        assertFalse(acceptsMime("text/plain", listOf("application/pdf")))
        assertTrue(acceptsMime("application/octet-stream", listOf("*/*")))
        assertTrue(acceptsMime("text/plain", emptyList()))
    }

    /** Sin esto Dúo Files no aparece en «Abrir desde». */
    @Test fun laAppSeDeclaraParaEntregarArchivos() {
        val manifest = listOf("../../app/src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
            .map { Paths.get(it) }.first { Files.exists(it) }
        val text = Files.readString(manifest)
        assertTrue(".PickActivity" in text && "android.intent.action.GET_CONTENT" in text)
    }
}
