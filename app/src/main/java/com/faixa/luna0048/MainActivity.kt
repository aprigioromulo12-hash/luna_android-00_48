package com.faixa.luna0048

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private val BgPhoenix = Color(0xFF090608)
private val CardPhoenix = Color(0xFF140B0E)
private val BorderPhoenix = Color(0xFF33181D)
private val FlameOrange = Color(0xFFFF5500)
private val EmberGold = Color(0xFFFFB300)
private val FlameMagenta = Color(0xFFFF1E6E)
private val CyanNoct = Color(0xFF38BDF8)
private val TextWarm = Color(0xFFFFF3E6)
private val TextEmberDim = Color(0xFFB89282)

private data class VoiceChunk(val isLuna: Boolean, val text: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgPhoenix,
                    surface = CardPhoenix,
                    primary = FlameOrange,
                    onPrimary = Color.Black,
                    onBackground = TextWarm,
                    onSurface = TextWarm
                )
            ) {
                LababaPhoenixScreen()
            }
        }
    }

    override fun onDestroy() {
        LunaEngine.unloadModel()
        super.onDestroy()
    }
}

private fun splitDuoVoiceChunks(text: String, persona: VoicePersona): List<VoiceChunk> {
    val clean = text.trim()
    if (clean.isEmpty()) return emptyList()

    if (persona == VoicePersona.LUNA) return listOf(VoiceChunk(true, clean))
    if (persona == VoicePersona.NOCT) return listOf(VoiceChunk(false, clean))

    val rawParts = clean
        .split(Regex("(?<=[.!?\\n])\\s+"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    if (rawParts.size <= 1) {
        return listOf(VoiceChunk(true, clean))
    }

    return rawParts.mapIndexed { idx, part ->
        VoiceChunk(isLuna = (idx % 2 == 0), text = part)
    }
}

@Composable
fun LababaPhoenixScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("luna_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var engineType by remember {
        val saved = prefs.getString("engine_type", EngineType.MOTOR_INTERNO.name)
        mutableStateOf(EngineType.entries.firstOrNull { it.name == saved } ?: EngineType.MOTOR_INTERNO)
    }
    var voicePersona by remember {
        val saved = prefs.getString("voice_persona", VoicePersona.DUO.name)
        mutableStateOf(VoicePersona.entries.firstOrNull { it.name == saved } ?: VoicePersona.DUO)
    }
    var selectedBrainId by remember {
        mutableStateOf(prefs.getString("selected_brain_id", AVAILABLE_BRAINS.first().id) ?: AVAILABLE_BRAINS.first().id)
    }
    var cpuThreads by remember { mutableIntStateOf(prefs.getInt("cpu_threads", 4)) }

    var ollamaUrl by remember {
        mutableStateOf(prefs.getString("ollama_url", "http://127.0.0.1:11434") ?: "http://127.0.0.1:11434")
    }
    var ollamaModel by remember {
        mutableStateOf(prefs.getString("ollama_model", "gemma3:1b") ?: "gemma3:1b")
    }
    var selectedMode by remember {
        mutableStateOf(LunaMode.entries[prefs.getInt("mode_idx", 0).coerceIn(0, LunaMode.entries.lastIndex)])
    }

    var messages by remember { mutableStateOf(loadMessages(prefs.getString("chat_json", null))) }
    var pinnedMemories by remember { mutableStateOf(loadStrings(prefs.getString("pinned_json", null))) }

    var inputText by remember { mutableStateOf("") }
    var isThinking by remember { mutableStateOf(false) }
    var streamingText by remember { mutableStateOf("") }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    var loadedFlag by remember { mutableStateOf(LunaEngine.loadedModelPath != null) }
    var showSettings by remember { mutableStateOf(false) }
    var showMemory by remember { mutableStateOf(false) }
    var showBrains by remember { mutableStateOf(false) }

    var speakingId by remember { mutableStateOf<Long?>(null) }
    var activeVoiceLabel by remember { mutableStateOf("") }
    val ttsQueue = remember { mutableListOf<VoiceChunk>() }

    var downloadingBrainId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadStatusText by remember { mutableStateOf("") }
    var downloadCancelRequested by remember { mutableStateOf(false) }
    var brainTick by remember { mutableIntStateOf(0) }

    val selectedBrain = remember(selectedBrainId) {
        AVAILABLE_BRAINS.firstOrNull { it.id == selectedBrainId } ?: AVAILABLE_BRAINS.first()
    }
    val hasSelectedBrainFile = remember(selectedBrain, brainTick) {
        LunaEngine.isBrainDownloaded(context, selectedBrain)
    }

    val ttsState = remember { mutableStateOf<TextToSpeech?>(null) }

    fun speakNextChunk(msgId: Long) {
        val engine = ttsState.value ?: return
        if (ttsQueue.isEmpty()) {
            speakingId = null
            activeVoiceLabel = ""
            return
        }
        val next = ttsQueue.removeAt(0)
        if (next.isLuna) {
            engine.setPitch(1.30f)
            engine.setSpeechRate(1.16f)
            activeVoiceLabel = "🌙 Luna"
        } else {
            engine.setPitch(0.78f)
            engine.setSpeechRate(1.02f)
            activeVoiceLabel = "🕶 Noct"
        }
        engine.speak(next.text, TextToSpeech.QUEUE_FLUSH, null, "msg_${msgId}_${ttsQueue.size}")
    }

    fun stopSpeaking() {
        ttsQueue.clear()
        ttsState.value?.stop()
        speakingId = null
        activeVoiceLabel = ""
    }

    fun startSpeaking(msgId: Long, fullText: String) {
        stopSpeaking()
        val chunks = splitDuoVoiceChunks(fullText, voicePersona)
        if (chunks.isEmpty()) return
        ttsQueue.addAll(chunks)
        speakingId = msgId
        speakNextChunk(msgId)
    }

    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.language = Locale("pt", "BR")
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        mainHandler.post {
                            val currentId = speakingId
                            if (currentId != null && ttsQueue.isNotEmpty()) {
                                speakNextChunk(currentId)
                            } else {
                                speakingId = null
                                activeVoiceLabel = ""
                            }
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        mainHandler.post {
                            ttsQueue.clear()
                            speakingId = null
                            activeVoiceLabel = ""
                        }
                    }
                })
            }
        }
        ttsState.value = engine
        onDispose {
            ttsQueue.clear()
            engine.stop()
            engine.shutdown()
            ttsState.value = null
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
        }
    }

    fun persistChat(newList: List<ChatMsg>) {
        messages = newList
        val arr = JSONArray()
        newList.takeLast(80).forEach {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("role", it.role)
                put("text", it.text)
                put("pinned", it.pinned)
            })
        }
        prefs.edit().putString("chat_json", arr.toString()).apply()
    }

    fun persistPinned(newPinned: List<String>) {
        pinnedMemories = newPinned
        val arr = JSONArray()
        newPinned.forEach { arr.put(it) }
        prefs.edit().putString("pinned_json", arr.toString()).apply()
    }

    fun exportBackup() {
        val backup = JSONObject().apply {
            put("app", "Lababa Fenix - Criado por Beto & Faixa")
            put("pinned", JSONArray(pinnedMemories))
            put("messages", JSONArray().apply {
                messages.forEach {
                    put(JSONObject().apply {
                        put("role", it.role)
                        put("text", it.text)
                    })
                }
            })
        }.toString(2)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Backup Lababa Fenix")
            putExtra(Intent.EXTRA_TEXT, backup)
        }
        context.startActivity(Intent.createChooser(intent, "Salvar backup do Lababà"))
    }

    fun sendMessage() {
        val text = inputText.trim()
        if (text.isEmpty() || isThinking) return

        if (engineType == EngineType.MOTOR_INTERNO && !LunaEngine.isBrainDownloaded(context, selectedBrain)) {
            showBrains = true
            return
        }

        inputText = ""
        val userMsg = ChatMsg(role = "user", text = text)
        val afterUser = messages + userMsg
        persistChat(afterUser)
        isThinking = true
        streamingText = ""

        activeJob = scope.launch {
            runCatching { listState.animateScrollToItem(afterUser.lastIndex) }
            try {
                val reply = if (engineType == EngineType.MOTOR_INTERNO) {
                    LunaEngine.streamInternalReply(
                        context = context,
                        brain = selectedBrain,
                        threads = cpuThreads,
                        mode = selectedMode,
                        persona = voicePersona,
                        pinnedMemories = pinnedMemories,
                        history = afterUser.dropLast(1),
                        userMsg = text,
                        onDeltaText = { partial ->
                            streamingText = partial
                        }
                    )
                } else {
                    LunaEngine.askOllamaNetwork(
                        baseUrl = ollamaUrl,
                        model = ollamaModel,
                        mode = selectedMode,
                        persona = voicePersona,
                        pinnedMemories = pinnedMemories,
                        history = afterUser.dropLast(1),
                        userMsg = text
                    )
                }
                loadedFlag = LunaEngine.loadedModelPath != null
                val botMsg = ChatMsg(role = "luna", text = reply)
                val finalMsgs = afterUser + botMsg
                persistChat(finalMsgs)
                runCatching { listState.animateScrollToItem(finalMsgs.lastIndex) }
            } catch (_: CancellationException) {
                val partial = streamingText.trim()
                if (partial.isNotEmpty()) {
                    persistChat(afterUser + ChatMsg(role = "luna", text = partial))
                }
            } catch (e: Exception) {
                val errMsg = ChatMsg(
                    role = "luna",
                    text = if (engineType == EngineType.MOTOR_INTERNO) {
                        "Não consegui rodar no motor interno: ${e.message}"
                    } else {
                        "Não alcancei o Ollama ($ollamaUrl).\nDetalhe: ${e.message}"
                    }
                )
                persistChat(afterUser + errMsg)
            } finally {
                streamingText = ""
                isThinking = false
                activeJob = null
                loadedFlag = LunaEngine.loadedModelPath != null
            }
        }
    }

    Scaffold(
        containerColor = BgPhoenix,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(CardPhoenix, Color(0xFF1F0D0F), CardPhoenix)
                        )
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "🐦‍🔥 LABABÀ",
                            color = EmberGold,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 15.sp
                        )
                        Spacer(Modifier.width(6.dp))
                        val badgeColor = if (engineType == EngineType.MOTOR_INTERNO) FlameOrange else CyanNoct
                        Text(
                            if (engineType == EngineType.MOTOR_INTERNO) "FÊNIX PURO" else "REDE",
                            color = badgeColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .border(1.dp, badgeColor, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        if (activeVoiceLabel.isNotEmpty()) {
                            "Falando agora: $activeVoiceLabel"
                        } else if (engineType == EngineType.MOTOR_INTERNO) {
                            val st = if (hasSelectedBrainFile) selectedBrain.title else "Baixe o cérebro em 🤖"
                            "Criado por Beto & Faixa • $st"
                        } else {
                            "Criado por Beto & Faixa • $ollamaModel"
                        },
                        color = if (activeVoiceLabel.isNotEmpty()) EmberGold else TextEmberDim,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }

                if (loadedFlag) {
                    Text(
                        "Liberar RAM",
                        color = FlameMagenta,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .border(1.dp, FlameMagenta, RoundedCornerShape(6.dp))
                            .clickable {
                                LunaEngine.unloadModel()
                                loadedFlag = false
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }

                TextButton(onClick = { showBrains = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("🤖", fontSize = 16.sp)
                }
                TextButton(onClick = { showMemory = true }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("🧠${pinnedMemories.size}", color = FlameMagenta, fontSize = 12.sp)
                }
                TextButton(onClick = { exportBackup() }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("💾", fontSize = 15.sp)
                }
                IconButton(onClick = { showSettings = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = "Configurar", tint = TextWarm)
                }
                IconButton(onClick = {
                    stopSpeaking()
                    persistChat(emptyList())
                }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Limpar", tint = TextEmberDim)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgPhoenix)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VoicePersona.entries.forEach { p ->
                    val active = voicePersona == p
                    Box(
                        modifier = Modifier
                            .border(
                                1.dp,
                                if (active) EmberGold else BorderPhoenix,
                                RoundedCornerShape(6.dp)
                            )
                            .background(
                                if (active) EmberGold.copy(alpha = 0.16f) else CardPhoenix,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                voicePersona = p
                                prefs.edit().putString("voice_persona", p.name).apply()
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) {
                        Text(
                            p.label,
                            color = if (active) EmberGold else TextEmberDim,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgPhoenix)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LunaMode.entries.forEachIndexed { idx, mode ->
                    val selected = mode == selectedMode
                    Box(
                        modifier = Modifier
                            .border(
                                1.dp,
                                if (selected) FlameOrange else BorderPhoenix,
                                RoundedCornerShape(6.dp)
                            )
                            .background(
                                if (selected) FlameOrange.copy(alpha = 0.16f) else CardPhoenix,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                selectedMode = mode
                                prefs.edit().putInt("mode_idx", idx).apply()
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            mode.label,
                            color = if (selected) FlameOrange else TextEmberDim,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            if (engineType == EngineType.MOTOR_INTERNO && !hasSelectedBrainFile) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .border(1.dp, FlameOrange, RoundedCornerShape(8.dp))
                        .background(CardPhoenix, RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        "Falta só baixar o cérebro offline (1ª vez)",
                        color = EmberGold,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Depois de baixar, o Lababà Fênix funciona 100% sem internet e sem Termux em qualquer celular.",
                        color = TextWarm,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { showBrains = true },
                        colors = ButtonDefaults.buttonColors(containerColor = FlameOrange, contentColor = Color.Black)
                    ) {
                        Text("Escolher e Baixar Cérebro", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 10.dp)
            ) {
                if (messages.isEmpty() && !isThinking) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("🐦‍🔥", fontSize = 36.sp)
                            Spacer(Modifier.height(6.dp))
                            Text("LABABÀ • MODO FÊNIX", color = EmberGold, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("Criado por Beto & Faixa", color = FlameMagenta, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Voz ativa: ${voicePersona.label}\n" +
                                    if (engineType == EngineType.MOTOR_INTERNO) {
                                        "App Puro Offline • ${selectedBrain.title}"
                                    } else {
                                        "Rede Wi-Fi • $ollamaUrl ($ollamaModel)"
                                    },
                                color = TextEmberDim,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                items(messages, key = { it.id }) { msg ->
                    val isUser = msg.role == "user"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 320.dp)
                                .border(
                                    1.dp,
                                    if (isUser) FlameMagenta else FlameOrange,
                                    RoundedCornerShape(8.dp)
                                )
                                .background(
                                    if (isUser) CardPhoenix else FlameOrange.copy(alpha = 0.08f),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (isUser) "FAIXA" else "🐦‍🔥 LUNA & NOCT",
                                    color = if (isUser) FlameMagenta else EmberGold,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        if (msg.pinned) "📌" else "📍",
                                        fontSize = 13.sp,
                                        modifier = Modifier.clickable {
                                            val updated = messages.map {
                                                if (it.id == msg.id) it.copy(pinned = !it.pinned) else it
                                            }
                                            persistChat(updated)
                                            if (!msg.pinned && !pinnedMemories.contains(msg.text)) {
                                                persistPinned(pinnedMemories + msg.text)
                                            } else if (msg.pinned) {
                                                persistPinned(pinnedMemories.filterNot { it == msg.text })
                                            }
                                        }
                                    )
                                    if (!isUser) {
                                        Text(
                                            if (speakingId == msg.id) "⏹" else "🔊",
                                            fontSize = 13.sp,
                                            modifier = Modifier.clickable {
                                                if (speakingId == msg.id) {
                                                    stopSpeaking()
                                                } else {
                                                    startSpeaking(msg.id, msg.text)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(msg.text, color = TextWarm, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                }

                if (isThinking) {
                    item {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 320.dp)
                                .border(1.dp, FlameOrange, RoundedCornerShape(8.dp))
                                .background(FlameOrange.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text("🐦‍🔥 LABABÀ", color = EmberGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                streamingText.ifBlank { "Pensando no celular..." },
                                color = if (streamingText.isBlank()) TextEmberDim else TextWarm,
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardPhoenix)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                        }
                        runCatching { voiceLauncher.launch(intent) }
                    }
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Falar", tint = EmberGold)
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Escreva para o Lababà...", color = TextEmberDim, fontSize = 13.sp) },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = FlameOrange,
                        unfocusedBorderColor = BorderPhoenix,
                        focusedTextColor = TextWarm,
                        unfocusedTextColor = TextWarm
                    )
                )

                Spacer(Modifier.width(6.dp))

                if (isThinking) {
                    IconButton(
                        onClick = {
                            LunaEngine.cancelGeneration()
                            activeJob?.cancel()
                        },
                        modifier = Modifier
                            .background(FlameMagenta, RoundedCornerShape(8.dp))
                            .size(46.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Parar", tint = Color.White)
                    }
                } else {
                    IconButton(
                        onClick = { sendMessage() },
                        modifier = Modifier
                            .background(FlameOrange, RoundedCornerShape(8.dp))
                            .size(46.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar", tint = Color.Black)
                    }
                }
            }
        }
    }

    if (showBrains) {
        AlertDialog(
            onDismissRequest = { if (downloadingBrainId == null) showBrains = false },
            containerColor = CardPhoenix,
            title = { Text("🤖 Cérebros Offline • Lababà", color = EmberGold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Escolha um cérebro para rodar direto dentro do APK (sem Termux):",
                        color = TextEmberDim,
                        fontSize = 12.sp
                    )
                    AVAILABLE_BRAINS.forEach { brain ->
                        val downloaded = remember(brainTick, brain.id) {
                            LunaEngine.isBrainDownloaded(context, brain)
                        }
                        val isSelected = selectedBrainId == brain.id
                        val isDownloadingThis = downloadingBrainId == brain.id
                        val isLoadedThis = loadedFlag && isSelected

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    if (isSelected) FlameOrange else BorderPhoenix,
                                    RoundedCornerShape(8.dp)
                                )
                                .background(BgPhoenix, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text(brain.title, color = TextWarm, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(brain.subtitle, color = TextEmberDim, fontSize = 11.sp)
                            Spacer(Modifier.height(6.dp))

                            if (isDownloadingThis) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = FlameOrange
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(downloadStatusText, color = EmberGold, fontSize = 11.sp)
                                    TextButton(onClick = { downloadCancelRequested = true }) {
                                        Text("Cancelar", color = FlameMagenta, fontSize = 11.sp)
                                    }
                                }
                            } else if (downloaded) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = {
                                            selectedBrainId = brain.id
                                            engineType = EngineType.MOTOR_INTERNO
                                            prefs.edit()
                                                .putString("selected_brain_id", brain.id)
                                                .putString("engine_type", EngineType.MOTOR_INTERNO.name)
                                                .apply()
                                            showBrains = false
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isSelected) FlameOrange else BorderPhoenix,
                                            contentColor = if (isSelected) Color.Black else TextWarm
                                        )
                                    ) {
                                        Text(if (isSelected) "Ativo ✓" else "Usar este", fontSize = 11.sp)
                                    }
                                    TextButton(onClick = {
                                        LunaEngine.deleteBrain(context, brain)
                                        loadedFlag = LunaEngine.loadedModelPath != null
                                        brainTick++
                                    }) {
                                        Text("Excluir", color = FlameMagenta, fontSize = 11.sp)
                                    }
                                    if (isLoadedThis) {
                                        Text("Na RAM", color = CyanNoct, fontSize = 10.sp)
                                    }
                                }
                            } else {
                                Button(
                                    enabled = downloadingBrainId == null,
                                    onClick = {
                                        downloadingBrainId = brain.id
                                        downloadProgress = 0f
                                        downloadCancelRequested = false
                                        downloadStatusText = "Conectando..."
                                        scope.launch {
                                            try {
                                                val ok = LunaEngine.downloadBrain(
                                                    context = context,
                                                    brain = brain,
                                                    isCancelled = { downloadCancelRequested },
                                                    onProgress = { got, total ->
                                                        val gotMb = got / (1024 * 1024)
                                                        if (total > 0) {
                                                            downloadProgress = (got.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                                            val totalMb = total / (1024 * 1024)
                                                            downloadStatusText = "$gotMb MB / $totalMb MB"
                                                        } else {
                                                            downloadStatusText = "$gotMb MB baixados"
                                                        }
                                                    }
                                                )
                                                if (ok) {
                                                    selectedBrainId = brain.id
                                                    engineType = EngineType.MOTOR_INTERNO
                                                    prefs.edit()
                                                        .putString("selected_brain_id", brain.id)
                                                        .putString("engine_type", EngineType.MOTOR_INTERNO.name)
                                                        .apply()
                                                    brainTick++
                                                }
                                            } catch (e: Exception) {
                                                downloadStatusText = "Erro: ${e.message}"
                                            } finally {
                                                downloadingBrainId = null
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange, contentColor = Color.Black)
                                ) {
                                    Text("Baixar Agora", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    if (downloadStatusText.startsWith("Erro:") && downloadingBrainId == null) {
                        Text(downloadStatusText, color = FlameMagenta, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = downloadingBrainId == null,
                    onClick = { showBrains = false }
                ) {
                    Text("Fechar", color = EmberGold)
                }
            }
        )
    }

    if (showSettings) {
        var tmpEngine by remember { mutableStateOf(engineType) }
        var tmpThreads by remember { mutableIntStateOf(cpuThreads) }
        var tmpUrl by remember { mutableStateOf(ollamaUrl) }
        var tmpModel by remember { mutableStateOf(ollamaModel) }

        AlertDialog(
            onDismissRequest = { showSettings = false },
            containerColor = CardPhoenix,
            title = { Text("⚙ Lababà Fênix • Motor", color = EmberGold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Criado por Beto & Faixa", color = FlameMagenta, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("Onde o Lababà pensa:", color = TextEmberDim, fontSize = 12.sp)
                    EngineType.entries.forEach { option ->
                        val active = tmpEngine == option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, if (active) FlameOrange else BorderPhoenix, RoundedCornerShape(6.dp))
                                .clickable { tmpEngine = option }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (active) "● ${option.label}" else "○ ${option.label}",
                                color = if (active) EmberGold else TextWarm,
                                fontSize = 13.sp
                            )
                        }
                    }

                    if (tmpEngine == EngineType.MOTOR_INTERNO) {
                        Text("Núcleos de CPU (Threads): $tmpThreads", color = TextEmberDim, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 4, 6).forEach { n ->
                                FilterChip(
                                    selected = tmpThreads == n,
                                    onClick = { tmpThreads = n },
                                    label = { Text("$n") }
                                )
                            }
                        }
                        if (loadedFlag) {
                            OutlinedButton(onClick = {
                                LunaEngine.unloadModel()
                                loadedFlag = false
                            }) {
                                Text("Descarregar modelo da RAM agora", color = FlameMagenta, fontSize = 12.sp)
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = tmpUrl,
                            onValueChange = { tmpUrl = it },
                            label = { Text("URL Ollama (Wi-Fi ou Termux)") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = tmpModel,
                            onValueChange = { tmpModel = it },
                            label = { Text("Modelo Ollama") },
                            singleLine = true
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        engineType = tmpEngine
                        cpuThreads = tmpThreads
                        ollamaUrl = tmpUrl.trim()
                        ollamaModel = tmpModel.trim()
                        prefs.edit()
                            .putString("engine_type", engineType.name)
                            .putInt("cpu_threads", cpuThreads)
                            .putString("ollama_url", ollamaUrl)
                            .putString("ollama_model", ollamaModel)
                            .apply()
                        showSettings = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange, contentColor = Color.Black)
                ) { Text("Salvar") }
            },
            dismissButton = {
                TextButton(onClick = { showSettings = false }) { Text("Cancelar", color = TextEmberDim) }
            }
        )
    }

    if (showMemory) {
        var newFact by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showMemory = false },
            containerColor = CardPhoenix,
            title = { Text("🧠 Memória Fixa (${pinnedMemories.size})", color = FlameMagenta, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newFact,
                            onValueChange = { newFact = it },
                            label = { Text("Novo fato fixo") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = {
                                if (newFact.isNotBlank()) {
                                    persistPinned(pinnedMemories + newFact.trim())
                                    newFact = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FlameOrange, contentColor = Color.Black)
                        ) { Text("+") }
                    }
                    pinnedMemories.forEachIndexed { idx, fact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, BorderPhoenix, RoundedCornerShape(6.dp))
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(fact, color = TextWarm, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text(
                                "✕",
                                color = FlameMagenta,
                                modifier = Modifier
                                    .clickable {
                                        persistPinned(pinnedMemories.filterIndexed { i, _ -> i != idx })
                                    }
                                    .padding(horizontal = 6.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMemory = false }) { Text("Fechar", color = EmberGold) }
            }
        )
    }
}

private fun loadMessages(raw: String?): List<ChatMsg> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ChatMsg(
                id = o.optLong("id", i.toLong() + 1L),
                role = o.optString("role", "user"),
                text = o.optString("text", ""),
                pinned = o.optBoolean("pinned", false)
            )
        }
    }.getOrDefault(emptyList())
}

private fun loadStrings(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        List(arr.length()) { i -> arr.getString(i) }
    }.getOrDefault(emptyList())
}
