package com.aisyria.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun VoiceScreen(onClose: () -> Unit) {
    val vm: VoiceViewModel = viewModel()
    val context = LocalContext.current

    val listening by vm.listening.collectAsState()
    val partial by vm.partial.collectAsState()
    val recognized by vm.recognized.collectAsState()
    val answer by vm.answer.collectAsState()
    val busy by vm.busy.collectAsState()
    val error by vm.error.collectAsState()
    val ttsAvailable by vm.ttsAvailable.collectAsState()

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
        if (granted) vm.startListening()
        else vm.error.value = "إذن الميكروفون مطلوب."
    }

    DisposableEffect(Unit) {
        onDispose {
            vm.stopListening()
            vm.stopSpeaking()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("محادثة صوتية", style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = {
                vm.stopListening()
                vm.stopSpeaking()
                onClose()
            }) {
                Icon(Icons.Default.Close, contentDescription = "إغلاق")
            }
        }

        Spacer(Modifier.height(16.dp))

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                when {
                    listening -> "أسمعك…"
                    busy -> "جاري التفكير…"
                    answer.isNotBlank() -> "الرد"
                    else -> "اضغط على الميكروفون وابدأ الكلام"
                },
                style = MaterialTheme.typography.titleMedium
            )

            FilledIconButton(
                onClick = {
                    if (listening) vm.stopListening()
                    else if (busy) { /* wait */ }
                    else if (permissionGranted) {
                        vm.answer.value = ""
                        vm.startListening()
                    } else launcher.launch(Manifest.permission.RECORD_AUDIO)
                },
                enabled = !busy,
                modifier = Modifier.size(96.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (listening) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    if (listening) Icons.Default.MicOff else Icons.Default.Mic,
                    contentDescription = "الميكروفون",
                    modifier = Modifier.size(40.dp)
                )
            }

            if (listening && partial.isNotBlank()) {
                Text(partial, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (recognized.isNotBlank()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("قلت:", style = MaterialTheme.typography.labelSmall)
                        Text(recognized, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }

            if (answer.isNotBlank()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(answer, style = MaterialTheme.typography.bodyLarge)
                        OutlinedButton(
                            onClick = { vm.speak(answer) },
                            enabled = ttsAvailable
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("اسمع مرة تانية")
                        }
                    }
                }
            }

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            if (!ttsAvailable) {
                Text(
                    "تحويل النص إلى كلام غير متوفر بالعربية على هذا الجهاز. ثبّت بيانات صوت Google العربية.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
