package com.flowstate.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AiSettingsDialog(context: Context, onDismiss: () -> Unit, onApplied: () -> Unit) {
    var engine by remember { mutableStateOf(AiSettings.engine(context)) }
    var endpoint by remember { mutableStateOf(AiSettings.endpoint(context)) }
    var model by remember { mutableStateOf(AiSettings.model(context)) }
    var apiKey by remember { mutableStateOf(AiSettings.apiKey(context)) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFFFFFCFA)
        ) {
            Column(
                Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("AI assistant settings", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3D5BA9))
                Text("Choose where FlowState's assistant runs.", fontSize = 12.sp, color = Color(0xFF66708A))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = engine == AiSettings.ENGINE_CLOUD,
                        onClick = { engine = AiSettings.ENGINE_CLOUD },
                        label = { Text("Cloud · recommended") }
                    )
                    FilterChip(
                        selected = engine == AiSettings.ENGINE_NATIVE,
                        onClick = { engine = AiSettings.ENGINE_NATIVE },
                        label = { Text("On-device Gemma") }
                    )
                }

                if (engine == AiSettings.ENGINE_CLOUD) {
                    OutlinedTextField(
                        value = endpoint,
                        onValueChange = { endpoint = it },
                        label = { Text("API base URL") },
                        placeholder = { Text("https://api.openai.com/v1") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Model") },
                        placeholder = { Text("gpt-4o-mini") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API key") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Text(
                        "The key is stored only in this app's private storage. Your task snapshot is sent to this provider when you send a message.",
                        fontSize = 11.sp,
                        color = Color(0xFF7B8192)
                    )
                    TextButton(onClick = {
                        scope.launch {
                            message = "Testing connection…"
                            AiSettings.save(context.applicationContext, engine, endpoint, model, apiKey)
                            val testEngine = CloudAi(context.applicationContext)
                            val result = withContext(Dispatchers.IO) { testEngine.generate("Reply with OK.", 8) }
                            message = result.take(300)
                        }
                    }) { Text("Test connection") }
                } else {
                    Text(
                        "On-device Gemma runs locally but may be slow or unavailable on this tablet. The bundled model stays installed and is only used when you select this mode.",
                        fontSize = 12.sp,
                        color = Color(0xFF66708A)
                    )
                }

                if (message.isNotBlank()) Text(message, fontSize = 12.sp, color = Color(0xFF3D5BA9))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(onClick = {
                        AiSettings.save(context.applicationContext, engine, endpoint, model, apiKey)
                        onApplied()
                        onDismiss()
                    }) { Text("Save & apply") }
                }
            }
        }
    }
}
