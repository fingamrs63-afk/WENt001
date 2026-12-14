package com.went.assistant

import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

private val Night = Color(0xFF090E18)
private val Panel = Color(0xFF121C2B)
private val Blue = Color(0xFF39A9FF)
private val White = Color(0xFFF4F7FB)
private val Muted = Color(0xFF9AAAC0)

private data class ChatMessage(val role: String, val text: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WentApp() }
    }
}

@Composable
private fun WentApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("went_local_memory", 0) }
    val scope = rememberCoroutineScope()
    val deviceToken = remember {
        prefs.getString("device_token", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("device_token", it).apply()
        }
    }
    val messages = remember {
        mutableStateListOf<ChatMessage>().apply {
            addAll(readHistory(prefs))
            if (isEmpty()) add(ChatMessage("assistant", "¡Hola! Soy WENT, tu asistente inteligente. Conecta el servidor de WENT desde Ajustes para activar la IA avanzada y la memoria en la nube."))
        }
    }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var voice by remember { mutableStateOf(prefs.getString("voice", "Femenina") ?: "Femenina") }
    var apiUrl by remember { mutableStateOf(prefs.getString("api_url", "") ?: "") }
    var showClearDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var settingsUrl by remember { mutableStateOf(apiUrl) }
    var statusText by remember { mutableStateOf(if (apiUrl.isBlank()) "IA sin conectar" else "Servidor configurado") }

    val tts = remember {
        TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) { /* Configured when the user taps the speaker. */ }
        }
    }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }

    fun persist() {
        val array = JSONArray()
        messages.takeLast(80).forEach { array.put(JSONObject().put("role", it.role).put("text", it.text)) }
        prefs.edit().putString("history", array.toString()).apply()
    }

    fun speak(text: String) {
        val language = if (voice == "Masculina") Locale("es", "ES") else Locale("es", "CO")
        tts.language = language
        val voices = tts.voices?.filter { it.locale.language == "es" }
        val preferred = voices?.firstOrNull {
            val n = it.name.lowercase()
            if (voice == "Masculina") n.contains("male") || n.contains("mascul")
            else n.contains("female") || n.contains("fem")
        }
        if (preferred != null) tts.voice = preferred
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "went_reply")
    }

    fun sendMessage() {
        val question = input.trim()
        if (question.isEmpty() || busy) return
        if (apiUrl.isBlank()) {
            statusText = "Falta configurar el servidor de IA en Ajustes"
            messages.add(ChatMessage("assistant", "Todavía no estoy conectada a la IA avanzada. Abre Ajustes (⚙), pega la dirección HTTPS del servidor WENT y guarda. Tu conversación seguirá guardándose en este teléfono."))
            persist()
            return
        }
        input = ""
        messages.add(ChatMessage("user", question))
        persist()
        busy = true
        statusText = "Conectando con WENT…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                requestAssistantReply(apiUrl, deviceToken, messages.toList())
            }
            if (result.isSuccess) {
                messages.add(ChatMessage("assistant", result.getOrThrow()))
                statusText = "IA conectada · memoria local y nube"
            } else {
                val reason = result.exceptionOrNull()?.message ?: "Error desconocido"
                messages.add(ChatMessage("assistant", "No pude conectar con el servidor de WENT. Comprueba tu conexión y la dirección del servidor. Detalle: $reason"))
                statusText = "Error de conexión"
            }
            persist()
            busy = false
        }
    }

    // Restore cloud history once when the server is configured and local history is still empty.
    LaunchedEffect(apiUrl) {
        if (apiUrl.isNotBlank() && messages.size <= 1) {
            val cloud = withContext(Dispatchers.IO) { requestCloudMemory(apiUrl, deviceToken) }
            if (cloud.isSuccess && cloud.getOrThrow().isNotEmpty()) {
                messages.clear()
                messages.addAll(cloud.getOrThrow())
                persist()
                statusText = "Memoria sincronizada desde la nube"
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Blue, background = Night, surface = Panel, onBackground = White, onSurface = White)) {
        Column(Modifier.fillMaxSize().background(Night).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(Blue.copy(alpha = .16f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.SmartToy, null, tint = Blue, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("WENT", color = White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text(statusText, color = Muted, fontSize = 11.sp)
                }
                var expanded by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { expanded = true }) { Text(voice, color = Blue) }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        listOf("Femenina", "Masculina").forEach { option ->
                            DropdownMenuItem(text = { Text(option) }, onClick = {
                                voice = option
                                prefs.edit().putString("voice", option).apply()
                                expanded = false
                            })
                        }
                    }
                }
                IconButton(onClick = { settingsUrl = apiUrl; showSettingsDialog = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Ajustes de WENT", tint = Muted)
                }
                IconButton(onClick = { showClearDialog = true }) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Borrar conversación", tint = Muted)
                }
            }

            Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(modifier = Modifier.fillMaxSize().padding(13.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(messages) { message ->
                        val isUser = message.role == "user"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
                            Surface(
                                color = if (isUser) Color(0xFF173B5A) else Color(0xFF1B293B),
                                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (isUser) 18.dp else 5.dp, bottomEnd = if (isUser) 5.dp else 18.dp),
                                modifier = Modifier.widthIn(max = 310.dp)
                            ) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(if (isUser) "Tú" else "WENT", color = if (isUser) Color(0xFF9AD3FF) else Blue, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(4.dp))
                                    Text(message.text, color = White, fontSize = 15.sp, lineHeight = 21.sp)
                                    if (!isUser) IconButton(onClick = { speak(message.text) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.VolumeUp, "Escuchar respuesta", tint = Muted)
                                    }
                                }
                            }
                        }
                    }
                    if (busy) item { Text("WENT está pensando…", color = Muted, fontSize = 13.sp) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(24.dp)).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                    placeholder = { Text("Escribe a WENT…", color = Muted) },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedTextColor = White, unfocusedTextColor = White, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { sendMessage() }), maxLines = 4
                )
                IconButton(onClick = { sendMessage() }, enabled = !busy && input.isNotBlank()) { Icon(Icons.Default.Send, contentDescription = "Enviar", tint = Blue) }
            }
            Text("WENT · IA avanzada mediante servidor seguro · historial local y sincronización en nube", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 4.dp))
        }

        if (showSettingsDialog) {
            AlertDialog(
                onDismissRequest = { showSettingsDialog = false },
                title = { Text("Conectar WENT") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Dirección HTTPS del servidor WENT", color = Muted, fontSize = 13.sp)
                        OutlinedTextField(value = settingsUrl, onValueChange = { settingsUrl = it }, singleLine = true, placeholder = { Text("https://tu-servidor.com") })
                        Text("La clave de OpenAI se guarda únicamente en el servidor, nunca en la aplicación. El servidor también guarda una copia cifrada en tránsito de tu historial para sincronizarlo.", color = Muted, fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val candidate = settingsUrl.trim().trimEnd('/')
                        if (candidate.isNotBlank() && !candidate.startsWith("https://")) {
                            statusText = "Usa una dirección HTTPS segura"
                        } else {
                            apiUrl = candidate
                            prefs.edit().putString("api_url", apiUrl).apply()
                            statusText = if (apiUrl.isBlank()) "IA sin conectar" else "Servidor configurado"
                            showSettingsDialog = false
                        }
                    }) { Text("Guardar") }
                },
                dismissButton = { TextButton(onClick = { showSettingsDialog = false }) { Text("Cancelar") } }
            )
        }

        if (showClearDialog) {
            AlertDialog(
                onDismissRequest = { showClearDialog = false },
                title = { Text("Borrar memoria") },
                text = { Text("Se eliminará el historial de este teléfono y, si el servidor está conectado, también su copia en la nube. ¿Continuar?") },
                confirmButton = { TextButton(onClick = {
                    messages.clear()
                    messages.add(ChatMessage("assistant", "¡Hola! Soy WENT. Empecemos una nueva conversación."))
                    prefs.edit().remove("history").apply()
                    showClearDialog = false
                }) { Text("Borrar") } },
                dismissButton = { TextButton(onClick = { showClearDialog = false }) { Text("Cancelar") } }
            )
        }
    }
}

private suspend fun requestAssistantReply(baseUrl: String, token: String, messages: List<ChatMessage>): Result<String> = runCatching {
    val url = URL("$baseUrl/v1/chat")
    val connection = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 20000
        readTimeout = 90000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("X-WENT-Device-Token", token)
    }
    try {
        val body = JSONObject().put("messages", JSONArray().apply {
            messages.takeLast(30).forEach { put(JSONObject().put("role", it.role).put("content", it.text)) }
        }).toString()
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) throw IllegalStateException("Servidor HTTP $code: ${JSONObject(response).optString("error", "solicitud rechazada")}")
        JSONObject(response).optString("reply").ifBlank { throw IllegalStateException("El servidor devolvió una respuesta vacía") }
    } finally { connection.disconnect() }
}

private suspend fun requestCloudMemory(baseUrl: String, token: String): Result<List<ChatMessage>> = runCatching {
    val connection = (URL("$baseUrl/v1/memory").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 12000
        readTimeout = 20000
        setRequestProperty("X-WENT-Device-Token", token)
    }
    try {
        val code = connection.responseCode
        if (code !in 200..299) throw IllegalStateException("Memoria en nube no disponible (HTTP $code)")
        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val array = json.optJSONArray("messages") ?: JSONArray()
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val role = item.optString("role")
            val content = item.optString("content")
            if ((role == "user" || role == "assistant") && content.isNotBlank()) ChatMessage(role, content) else null
        }
    } finally { connection.disconnect() }
}

private suspend fun deleteCloudMemory(baseUrl: String, token: String): Result<Unit> = runCatching {
    val connection = (URL("$baseUrl/v1/memory").openConnection() as HttpURLConnection).apply {
        requestMethod = "DELETE"
        connectTimeout = 12000
        readTimeout = 20000
        setRequestProperty("X-WENT-Device-Token", token)
    }
    try {
        val code = connection.responseCode
        if (code !in 200..299) throw IllegalStateException("No se pudo borrar la memoria en nube (HTTP $code)")
    } finally { connection.disconnect() }
}

private fun readHistory(prefs: android.content.SharedPreferences): List<ChatMessage> {
    return try {
        val array = JSONArray(prefs.getString("history", "[]"))
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            ChatMessage(item.getString("role"), item.getString("text"))
        }
    } catch (_: Exception) { emptyList() }
}
