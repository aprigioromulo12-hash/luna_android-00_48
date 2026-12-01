package com.faixa.luna0048

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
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

private val BgDark = Color(0xFF070A0E)
private val CardDark = Color(0xFF0D131A)
private val BorderDark = Color(0xFF1A2C22)
private val GreenNeon = Color(0xFF00FF66)
private val MagentaNeon = Color(0xFFFF007F)
private val CyanInfo = Color(0xFF38BDF8)
private val TextMain = Color(0xFFE0F8E9)
private val TextDim = Color(0xFF7DA58D)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgDark,
                    surface = CardDark,
                    primary = GreenNeon,
                    onPrimary = Color.Black,
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                LunaScreen()
            }
        }
    }

    override fun onDestroy() {
        LunaEngine.unloadModel()
        super.onDestroy()
    }
}

@Composable
fun LunaScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("luna_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var engineType by remember {
        val saved = prefs.getString("engine_type", EngineType.MOTOR_INTERNO.name)
        mutableStateOf(
            EngineType.entries.firstOrNull { it.name == saved } ?: EngineType.MOTOR_INTERNO
        )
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

    val tts = remember {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.language = Locale("pt", "BR")
                engine?.setSpeechRate(1.12f)
            }
        }
        engine
    }

    DisposableEffect(Unit) {
        onDispose {
            tts.stop()
            tts.shutdown()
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
            put("app", "Luna 00_48 Android App Puro")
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
            putExtra(Intent.EXTRA_SUBJECT, "Backup Luna 00_48")
            putExtra(Intent.EXTRA_TEXT, backup)
        }
        context.startActivity(Intent.createChooser(intent, "Salvar backup da LUNA"))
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
        containerColor = BgDark,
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
                    .background(CardDark)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "LUNA 00_48",
                            color = GreenNeon,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 15.sp
                        )
                        Spacer(Modifier.width(6.dp))
                        val badgeColor = if (engineType == EngineType.MOTOR_INTERNO) GreenNeon else CyanInfo
                        Text(
                            if (engineType == EngineType.MOTOR_INTERNO) "APP PURO" else "REDE",
                            color = badgeColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .border(1.dp, badgeColor, RoundedCornerShape(4.dp))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        if (engineType == EngineType.MOTOR_INTERNO) {
                            if (hasSelectedBrainFile) selectedBrain.title else "Nenhum cérebro baixado"
                        } else {
                            "$ollamaModel • $ollamaUrl"
                        },
                        color = TextDim,
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }

                if (loadedFlag) {
                    Text(
                        "Liberar RAM",
                        color = MagentaNeon,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .border(1.dp, MagentaNeon, RoundedCornerShape(6.dp))
                            .clickable {
                                LunaEngine.unloadModel()
                                loadedFlag = false
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }

                TextButton(onClick = { showBrains = true }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Text("🤖", fontSize = 16.sp)
                }
                TextButton(onClick = { showMemory = true }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Text("🧠${pinnedMemories.size}", color = MagentaNeon, fontSize = 12.sp)
                }
                TextButton(onClick = { exportBackup() }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Text("💾", fontSize = 15.sp)
                }
                IconButton(onClick = { showSettings = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = "Configurar", tint = TextMain)
                }
                IconButton(onClick = { persistChat(emptyList()) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Limpar", tint = TextDim)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BgDark)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LunaMode.entries.forEachIndexed { idx, mode ->
                    val selected = mode == selectedMode
                    Box(
                        modifier = Modifier
                            .border(
                                1.dp,
                                if (selected) GreenNeon else BorderDark,
                                RoundedCornerShape(6.dp)
                            )
                            .background(
                                if (selected) GreenNeon.copy(alpha = 0.14f) else CardDark,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                selectedMode = mode
                                prefs.edit().putInt("mode_idx", idx).apply()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            mode.label,
                            color = if (selected) GreenNeon else TextDim,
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
                        .border(1.dp, GreenNeon, RoundedCornerShape(8.dp))
                        .background(CardDark, RoundedCornerShape(8.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        "Falta só baixar o cérebro offline (1ª vez)",
                        color = GreenNeon,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Depois de baixar, a LUNA funciona 100% sem internet e sem Termux em qualquer celular.",
                        color = TextMain,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { showBrains = true },
                        colors = ButtonDefaults.buttonColors(containerColor = GreenNeon, contentColor = Color.Black)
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
                                .padding(top = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("LUNA 00_48 PRONTA", color = GreenNeon, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (engineType == EngineType.MOTOR_INTERNO) {
                                    "Modo App Puro ativo.\nCérebro: ${selectedBrain.title}"
                                } else {
                                    "Modo Rede ativo.\nServidor: $ollamaUrl ($ollamaModel)"
                                },
                                color = TextDim,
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
                                    if (isUser) MagentaNeon else GreenNeon,
                                    RoundedCornerShape(8.dp)
                                )
                                .background(
                                    if (isUser) CardDark else GreenNeon.copy(alpha = 0.06f),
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
                                    if (isUser) "FAIXA" else "LUNA",
                                    color = if (isUser) MagentaNeon else GreenNeon,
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
                                                    tts.stop()
                                                    speakingId = null
                                                } else {
                                                    speakingId = msg.id
                                                    tts.speak(msg.text, TextToSpeech.QUEUE_FLUSH, null, msg.id.toString())
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(msg.text, color = TextMain, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                }

                if (isThinking) {
                    item {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 320.dp)
                                .border(1.dp, GreenNeon, RoundedCornerShape(8.dp))
                                .background(GreenNeon.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text("LUNA", color = GreenNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                streamingText.ifBlank { "Pensando no celular..." },
                                color = if (streamingText.isBlank()) TextDim else TextMain,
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
                    .background(CardDark)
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
                    Icon(Icons.Default.Mic, contentDescription = "Falar", tint = GreenNeon)
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Escreva para a LUNA...", color = TextDim, fontSize = 13.sp) },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = GreenNeon,
                        unfocusedBorderColor = BorderDark,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain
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
                            .background(MagentaNeon, RoundedCornerShape(8.dp))
                            .size(46.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Parar", tint = Color.White)
                    }
                } else {
                    IconButton(
                        onClick = { sendMessage() },
                        modifier = Modifier
                            .background(GreenNeon, RoundedCornerShape(8.dp))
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
            containerColor = CardDark,
            title = { Text("🤖 Cérebros Offline", color = GreenNeon, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Escolha um cérebro para rodar direto dentro do APK (sem Termux):",
                        color = TextDim,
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
                                    if (isSelected) GreenNeon else BorderDark,
                                    RoundedCornerShape(8.dp)
                                )
                                .background(BgDark, RoundedCornerShape(8.dp))
                                .padding(10.dp)
                        ) {
                            Text(brain.title, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(brain.subtitle, color = TextDim, fontSize = 11.sp)
                            Spacer(Modifier.height(6.dp))

                            if (isDownloadingThis) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = GreenNeon
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(downloadStatusText, color = GreenNeon, fontSize = 11.sp)
                                    TextButton(onClick = { downloadCancelRequested = true }) {
                                        Text("Cancelar", color = MagentaNeon, fontSize = 11.sp)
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
                                            containerColor = if (isSelected) GreenNeon else BorderDark,
                                            contentColor = if (isSelected) Color.Black else TextMain
                                        )
                                    ) {
                                        Text(if (isSelected) "Ativo ✓" else "Usar este", fontSize = 11.sp)
                                    }
                                    TextButton(onClick = {
                                        LunaEngine.deleteBrain(context, brain)
                                        loadedFlag = LunaEngine.loadedModelPath != null
                                        brainTick++
                                    }) {
                                        Text("Excluir", color = MagentaNeon, fontSize = 11.sp)
                                    }
                                    if (isLoadedThis) {
                                        Text("Na RAM", color = CyanInfo, fontSize = 10.sp)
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
                                    colors = ButtonDefaults.buttonColors(containerColor = GreenNeon, contentColor = Color.Black)
                                ) {
                                    Text("Baixar Agora", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    if (downloadStatusText.startsWith("Erro:") && downloadingBrainId == null) {
                        Text(downloadStatusText, color = MagentaNeon, fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = downloadingBrainId == null,
                    onClick = { showBrains = false }
                ) {
                    Text("Fechar", color = GreenNeon)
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
            containerColor = CardDark,
            title = { Text("⚙ Motor & Rede", color = GreenNeon, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Onde a LUNA pensa:", color = TextDim, fontSize = 12.sp)
                    EngineType.entries.forEach { option ->
                        val active = tmpEngine == option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, if (active) GreenNeon else BorderDark, RoundedCornerShape(6.dp))
                                .clickable { tmpEngine = option }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (active) "● ${option.label}" else "○ ${option.label}",
                                color = if (active) GreenNeon else TextMain,
                                fontSize = 13.sp
                            )
                        }
                    }

                    if (tmpEngine == EngineType.MOTOR_INTERNO) {
                        Text("Núcleos de CPU (Threads): $tmpThreads", color = TextDim, fontSize = 12.sp)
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
                                Text("Descarregar modelo da RAM agora", color = MagentaNeon, fontSize = 12.sp)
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
                    colors = ButtonDefaults.buttonColors(containerColor = GreenNeon, contentColor = Color.Black)
                ) { Text("Salvar") }
            },
            dismissButton = {
                TextButton(onClick = { showSettings = false }) { Text("Cancelar", color = TextDim) }
            }
        )
    }

    if (showMemory) {
        var newFact by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showMemory = false },
            containerColor = CardDark,
            title = { Text("🧠 Memória Fixa (${pinnedMemories.size})", color = MagentaNeon, fontSize = 16.sp) },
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
                        Button(onClick = {
                            if (newFact.isNotBlank()) {
                                persistPinned(pinnedMemories + newFact.trim())
                                newFact = ""
                            }
                        }) { Text("+") }
                    }
                    pinnedMemories.forEachIndexed { idx, fact ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, BorderDark, RoundedCornerShape(6.dp))
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(fact, color = TextMain, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text(
                                "✕",
                                color = MagentaNeon,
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
                TextButton(onClick = { showMemory = false }) { Text("Fechar", color = GreenNeon) }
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
