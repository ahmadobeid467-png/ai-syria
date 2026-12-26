package com.aisyria.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun VoiceScreen(onClose: () -> Unit) {
    val vm: VoiceViewModel = viewModel()
    val context = LocalContext.current

    val state by vm.state.collectAsState()
    val partial by vm.partial.collectAsState()
    val error by vm.error.collectAsState()
    val muted by vm.muted.collectAsState()
    val ttsAvailable by vm.ttsAvailable.collectAsState()
    val messages by vm.messages.collectAsState()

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
        onDispose {
            vm.stopAll()
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    // حركة الدائرة
    val infinite = rememberInfiniteTransition(label = "pulse")
    val pulse by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                )
            )
    ) {
        // رأس: إنهاء
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.End
        ) {
            IconButton(
                onClick = {
                    vm.stopAll()
                    onClose()
                }
            ) {
                Icon(Icons.Default.CallEnd, contentDescription = "إنهاء", tint = secondary)
            }
        }

        // الدائرة الوسطى + الحالة
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    // هالة
                    Box(
                        modifier = Modifier
                            .size(220.dp)
                            .scale(if (state == VoiceViewModel.State.IDLE) 1f else pulse)
                            .clip(CircleShape)
                            .background(
                                when (state) {
                                    VoiceViewModel.State.LISTENING -> primary.copy(alpha = 0.25f)
                                    VoiceViewModel.State.THINKING -> Color(0xFF1E88E5).copy(alpha = 0.22f)
                                    VoiceViewModel.State.SPEAKING -> secondary.copy(alpha = 0.25f)
                                    else -> primary.copy(alpha = 0.10f)
                                }
                            )
                    )

                    // الدائرة الكبيرة — زر
                    Box(
                        modifier = Modifier
                            .size(150.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        when (state) {
                                            VoiceViewModel.State.LISTENING -> primary
                                            VoiceViewModel.State.THINKING -> Color(0xFF1E88E5)
                                            VoiceViewModel.State.SPEAKING -> secondary
                                            else -> primary.copy(alpha = 0.75f)
                                        },
                                        when (state) {
                                            VoiceViewModel.State.LISTENING -> primary.copy(alpha = 0.7f)
                                            VoiceViewModel.State.THINKING -> Color(0xFF1565C0)
                                            VoiceViewModel.State.SPEAKING -> secondary.copy(alpha = 0.7f)
                                            else -> primary.copy(alpha = 0.5f)
                                        }
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "الميكروفون",
                            tint = Color.White,
                            modifier = Modifier.size(64.dp)
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))

                Text(
                    text = when {
                        !started -> "اضغط للمحادثة"
                        state == VoiceViewModel.State.LISTENING -> "أسمعك…"
                        state == VoiceViewModel.State.THINKING -> "يفكّر…"
                        state == VoiceViewModel.State.SPEAKING -> "يتحدث…"
                        else -> "اضغط للمحادثة"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    color = when (state) {
                        VoiceViewModel.State.THINKING -> Color(0xFF1E88E5)
                        VoiceViewModel.State.SPEAKING -> secondary
                        else -> primary
                    }
                )

                if (state == VoiceViewModel.State.LISTENING && partial.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        partial,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }

                if (!started) {
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            if (permissionGranted) {
                                started = true
                                vm.startContinuous()
                            } else {
                                launcher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    ) {
                        Text("ابدأ المحادثة")
                    }
                }

                error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }

                if (!ttsAvailable) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "صوت الرد غير متوفر بالعربية. ثبّت حزمة صوت Google.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }
        }

        // نص المحادثة أسفل
        if (messages.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(messages) { msg ->
                        val isUser = msg.role == "user"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isUser) primary.copy(alpha = 0.15f)
                                else secondary.copy(alpha = 0.12f),
                                modifier = Modifier.widthIn(max = 280.dp)
                            ) {
                                Text(
                                    text = msg.text,
                                    modifier = Modifier.padding(10.dp),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }

        // أزرار سفلية
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
        ) {
            OutlinedIconButton(
                onClick = { vm.toggleMute() },
                modifier = Modifier.size(64.dp)
            ) {
                Icon(
                    if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                    contentDescription = "كتم"
                )
            }

            if (started) {
                FilledIconButton(
                    onClick = { vm.stopAll(); started = false },
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = secondary
                    )
                ) {
                    Icon(Icons.Default.CallEnd, contentDescription = "إنهاء")
                }
            }
        }
    }
}
