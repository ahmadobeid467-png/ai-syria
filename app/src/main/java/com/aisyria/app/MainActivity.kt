package com.aisyria.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AiSyriaTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Welcome()
                }
            }
        }
    }
}

@Composable
private fun Welcome() {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "AI Syria",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "ذكاء يصنع المستقبل 🇸🇾",
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}

@Composable
private fun AiSyriaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}

private val LightColors = androidx.compose.material3.lightColorScheme(
    primary = Color(0xFF0B6E4F),
    onPrimary = Color.White,
    secondary = Color(0xFFD62828),
    onSecondary = Color.White,
    background = Color(0xFFF7F8F5),
    onBackground = Color(0xFF121412),
    surface = Color.White,
    onSurface = Color(0xFF121412),
    surfaceVariant = Color(0xFFE7EFE9),
    onSurfaceVariant = Color(0xFF3F4A43),
    error = Color(0xFFB3261E)
)

private val DarkColors = androidx.compose.material3.darkColorScheme(
    primary = Color(0xFF4CC38A),
    onPrimary = Color(0xFF002114),
    secondary = Color(0xFFFF6B6B),
    onSecondary = Color(0xFF3A0000),
    background = Color(0xFF0D110E),
    onBackground = Color(0xFFE2E9E3),
    surface = Color(0xFF151A16),
    onSurface = Color(0xFFE2E9E3),
    surfaceVariant = Color(0xFF243028),
    onSurfaceVariant = Color(0xFFBFCBC2),
    error = Color(0xFFFFB4AB)
)
