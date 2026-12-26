package com.aisyria.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun VoiceScreen(onClose: () -> Unit) {
    val vm: VoiceViewModel = viewModel()
    val context = LocalContext.current

    val state by vm.state.collectAsState()
    val error by vm.error.collectAsState()
    val muted by vm.muted.collectAsState()
    val lastRecognized by vm.lastRecognized.collectAsState()

    var started by remember { mutableStateOf(false) }
    var permissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
        )
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        if (granted) {
            started = true
            vm.startContinuous()
        } else {
            vm.error.value = "إذن الميكروفون مطلوب."
        }
    }

    DisposableEffect(Unit) {
        onDispose { vm.stopAll() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleBtn(
                icon = Icons.Default.Tune,
                onClick = { vm.testTts() },
                bg = Color(0xFFF5F5F5),
                tint = Color.Black
            )
            CircleBtn(
                icon = Icons.Default.Menu,
                onClick = { vm.stopAll(); onClose() },
                bg = Color(0xFFF5F5F5),
                tint = Color.Black
            )
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            VoiceOrb(
                state = state,
                onClick = {
                    if (!started) {
                        if (permissionGranted) {
                            started = true
                            vm.startContinuous()
                        } else {
                            launcher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    } else if (state == VoiceViewModel.State.LISTENING) {
                        vm.stopAll()
                        started = false
                    }
                }
            )

            Spacer(Modifier.height(20.dp))

            Text(
                text = when {
                    !started -> "اضغط للمحادثة"
                    state == VoiceViewModel.State.LISTENING -> "أسمعك…"
                    state == VoiceViewModel.State.THINKING -> "يفكّر…"
                    state == VoiceViewModel.State.SPEAKING -> "يتحدث…"
                    else -> "اضغط للمحادثة"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFF666666)
            )

            if (lastRecognized.isNotBlank() && state != VoiceViewModel.State.LISTENING) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "سمعت: $lastRecognized",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFAAAAAA)
                )
            }

            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFD32F2F)
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircleBtn(
                icon = Icons.Default.Close,
                onClick = { vm.stopAll(); onClose() },
                bg = Color.Black,
                tint = Color.White,
                size = 48.dp
            )

            CircleBtn(
                icon = if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                onClick = { vm.toggleMute() },
                bg = Color(0xFFF5F5F5),
                tint = Color.Black,
                size = 48.dp
            )

            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFFF5F5F5)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "اسأل AI Syria...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF888888)
                    )
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = Color.Black
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceOrb(
    state: VoiceViewModel.State,
    onClick: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "orb")

    val pulseScale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = if (state == VoiceViewModel.State.IDLE) 1f else 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    VoiceViewModel.State.LISTENING -> 1200
                    VoiceViewModel.State.SPEAKING -> 800
                    VoiceViewModel.State.THINKING -> 1500
                    else -> 3000
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    val colors = when (state) {
        VoiceViewModel.State.LISTENING -> listOf(
            Color.White.copy(alpha = 0.55f),
            Color(0xFFBBDEFB),
            Color(0xFF64B5F6),
            Color(0xFF1E88E5)
        )
        VoiceViewModel.State.THINKING -> listOf(
            Color.White.copy(alpha = 0.7f),
            Color(0xFFDCE8F5),
            Color(0xFF90CAF9),
            Color(0xFF42A5F5)
        )
        VoiceViewModel.State.SPEAKING -> listOf(
            Color.White.copy(alpha = 0.45f),
            Color(0xFFD1C4E9),
            Color(0xFF7E57C2),
            Color(0xFF5E35B1)
        )
        else -> listOf(
            Color.White.copy(alpha = 0.75f),
            Color(0xFFF0F4F8),
            Color(0xFFE1EAF5),
            Color(0xFFC5D9EC)
        )
    }

    Box(
        modifier = Modifier
            .size(260.dp)
            .scale(pulseScale)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to colors[0],
                        0.35f to colors[1],
                        0.72f to colors[2],
                        1.0f to colors[3]
                    )
                )
            )
            .clickable(onClick = onClick)
    )
}

@Composable
private fun CircleBtn(
    icon: ImageVector,
    onClick: () -> Unit,
    bg: Color,
    tint: Color,
    size: Dp = 44.dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size * 0.5f)
        )
    }
}
