package dev.triplog

import android.os.Bundle
import dev.triplog.fleet.FleetApp
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

private val tripColors = lightColorScheme(
    primary = Color(0xFF205B44),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4EDE1),
    onPrimaryContainer = Color(0xFF163F30),
    background = Color(0xFFF8F7F1),
    surface = Color(0xFFF8F7F1),
    onSurface = Color(0xFF1A2921),
    onSurfaceVariant = Color(0xFF4D5C52),
    outline = Color(0xFF798379),
    outlineVariant = Color(0xFFD3D9CE),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = tripColors) { FleetApp() }
        }
    }
}
