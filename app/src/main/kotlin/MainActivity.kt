package app.duofiles.manager

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.content.Intent

class MainActivity : ComponentActivity() {
    private var granted by mutableStateOf(false)
    private val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    private fun hasAccess() =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun ask() {
        if (Build.VERSION.SDK_INT >= 30) startActivity(Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        else request.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    override fun onResume() { super.onResume(); granted = hasAccess() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        setContent {
            val system = isSystemInDarkTheme()
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", system)) }
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding()) {
                        if (granted) Browser(dark) { dark = !dark; prefs.edit().putBoolean("dark", dark).apply() }
                        else Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                            Text("Dúo Files necesita acceso al almacenamiento para mostrar y administrar tus archivos. Sin ese permiso no puede funcionar.")
                            Spacer(Modifier.height(24.dp))
                            Button(onClick = ::ask) { Text("Conceder acceso") }
                        }
                    }
                }
            }
        }
    }
}
