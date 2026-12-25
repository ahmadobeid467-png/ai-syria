package com.aisyria.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aisyria.app.util.SettingsStore

@Composable
fun SettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val vm: ChatViewModel = viewModel()

    var key by remember { mutableStateOf(SettingsStore.apiKey(context)) }
    var showKey by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val testing by vm.testing.collectAsState()
    val testResult by vm.testResult.collectAsState()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعدادات المفتاح") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "أدخل GitHub PAT مع صلاحية Models: Read. المفتاح يُحفظ على جهازك فقط.",
                    style = MaterialTheme.typography.bodySmall
                )

                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it; message = null },
                    label = { Text("GitHub PAT") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None
                        else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )

                TextButton(onClick = { showKey = !showKey }) {
                    Text(if (showKey) "إخفاء المفتاح" else "إظهار المفتاح")
                }

                OutlinedButton(
                    onClick = {
                        SettingsStore.setApiKey(context, key)
                        message = "تم الحفظ"
                        vm.clearTestResult()
                        vm.testConnection()
                    },
                    enabled = !testing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (testing) "جاري الاختبار…" else "حفظ واختبار")
                }

                message?.let {
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }

                testResult?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}
