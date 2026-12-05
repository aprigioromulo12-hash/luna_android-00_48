package com.faixa.luna0048

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import java.io.ByteArrayOutputStream
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

private val BgDark = Color(0xFF0A080C)
private val SurfaceDark = Color(0xFF140F16)
private val CardDark = Color(0xFF1D1313)
private val EmeraldCard = Color(0xFF111A15)
private val Emerald = Color(0xFF00E676)
private val EmberOrange = Color(0xFFFF6A00)
private val PhoenixGold = Color(0xFFFFB300)
private val NeonRose = Color(0xFFFF2E63)
private val NeonCyan = Color(0xFF38BDF8)
private val TextMain = Color(0xFFF6EFEA)
private val TextDim = Color(0xFFA79992)
private val BorderDim = Color(0xFF3A2626)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String,
    val text: String,
    val time: String,
    val mediaLabel: String = ""
)

data class PendingMedia(
    val name: String,
    val mimeType: String,
    val base64Data: String,
    val isVideo: Boolean
)

enum class VoiceProfile(val label: String) {
    DUO("🐦‍🔥 Luna + Noct"),
    LUNA("🌙 Só Luna"),
    NOCT("👓 Só Noct")
}

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val speechQueue = ArrayDeque<SpeechChunk>()
    private var isSpeakingState by mutableStateOf(false)
    private var availablePtVoices by mutableStateOf<List<Voice>>(emptyList())

    private var selectedLunaVoiceName by mutableStateOf("")
    private var selectedNoctVoiceName by mutableStateOf("")
    private var lunaPitch by mutableStateOf(1.04f)
    private var noctPitch by mutableStateOf(0.92f)
    private var speechRate by mutableStateOf(1.03f)

    data class SpeechChunk(
        val text: String,
        val isLuna: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadVoicePrefs()
        tts = TextToSpeech(this, this)
        setContent {
            AlababaUnifiedApp()
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("pt", "BR")
            ttsReady = true
            refreshPtVoices()
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    mainHandler.post { playNextChunk() }
                }
                override fun onError(utteranceId: String?) {
                    mainHandler.post { playNextChunk() }
                }
            })
        }
    }

    private fun refreshPtVoices() {
        val voices = try {
            tts?.voices
                ?.filter { it.locale.language.equals("pt", ignoreCase = true) }
                ?.sortedWith(
                    compareBy<Voice> { !it.locale.country.equals("BR", ignoreCase = true) }
                        .thenBy { it.isNetworkConnectionRequired }
                        .thenBy { it.name }
                )
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        availablePtVoices = voices
        if (voices.isNotEmpty()) {
            if (selectedLunaVoiceName.isBlank() || voices.none { it.name == selectedLunaVoiceName }) {
                selectedLunaVoiceName = voices.firstOrNull {
                    it.name.contains("female", true) ||
                        it.name.contains("sfb", true) ||
                        it.name.contains("ptb-x-afs", true)
                }?.name ?: voices.first().name
            }
            if (selectedNoctVoiceName.isBlank() || voices.none { it.name == selectedNoctVoiceName }) {
                selectedNoctVoiceName = voices.firstOrNull {
                    it.name != selectedLunaVoiceName && (
                        it.name.contains("male", true) ||
                            it.name.contains("sfd", true) ||
                            it.name.contains("ptb-x-pte", true) ||
                            it.name.contains("ptd", true)
                        )
                }?.name ?: voices.getOrElse(1) { voices.first() }.name
            }
        }
    }

    private fun speakMessage(rawText: String, profile: VoiceProfile) {
        if (!ttsReady || rawText.isBlank()) return
        stopSpeaking()

        val clean = LunaEngine.cleanText(rawText)
        val sentences = clean
            .split(Regex("(?<=[.!?\\n])\\s+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (sentences.isEmpty()) return

        sentences.forEachIndexed { idx, part ->
            val useLuna = when (profile) {
                VoiceProfile.LUNA -> true
                VoiceProfile.NOCT -> false
                VoiceProfile.DUO -> idx % 2 == 0
            }
            speechQueue.addLast(SpeechChunk(part, useLuna))
        }
        isSpeakingState = true
        playNextChunk()
    }

    private fun playNextChunk() {
        val engine = tts ?: return
        if (speechQueue.isEmpty()) {
            isSpeakingState = false
            return
        }
        val chunk = speechQueue.removeFirst()
        val targetVoiceName = if (chunk.isLuna) selectedLunaVoiceName else selectedNoctVoiceName
        availablePtVoices.firstOrNull { it.name == targetVoiceName }?.let { voice ->
            try {
                engine.voice = voice
            } catch (_: Exception) {
            }
        }
        engine.setPitch(if (chunk.isLuna) lunaPitch else noctPitch)
        engine.setSpeechRate(speechRate)
        val id = "alababa_${System.nanoTime()}"
        engine.speak(chunk.text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun stopSpeaking() {
        speechQueue.clear()
        tts?.stop()
        isSpeakingState = false
    }

    private fun loadVoicePrefs() {
        val prefs = getSharedPreferences("lababa_prefs", Context.MODE_PRIVATE)
        selectedLunaVoiceName = prefs.getString("luna_voice", "") ?: ""
        selectedNoctVoiceName = prefs.getString("noct_voice", "") ?: ""
        lunaPitch = prefs.getFloat("luna_pitch", 1.04f).coerceIn(0.80f, 1.20f)
        noctPitch = prefs.getFloat("noct_pitch", 0.92f).coerceIn(0.75f, 1.15f)
        speechRate = prefs.getFloat("speech_rate", 1.03f).coerceIn(0.80f, 1.35f)
    }

    private fun saveVoicePrefs() {
        getSharedPreferences("lababa_prefs", Context.MODE_PRIVATE).edit()
            .putString("luna_voice", selectedLunaVoiceName)
            .putString("noct_voice", selectedNoctVoiceName)
            .putFloat("luna_pitch", lunaPitch)
            .putFloat("noct_pitch", noctPitch)
            .putFloat("speech_rate", speechRate)
            .apply()
    }

    override fun onDestroy() {
        stopSpeaking()
        tts?.shutdown()
        super.onDestroy()
    }

    @Composable
    private fun AlababaUnifiedApp() {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val listState = rememberLazyListState()

        val panelBitmap = remember {
            runCatching {
                context.assets.open("painel_faixa.img").use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull()
        }

        // "home" = Painel com arte | "chat" = Conversa IA | "orca" = OrçaFácil PDF
        var currentScreen by remember { mutableStateOf("home") }
        var messages by remember { mutableStateOf(loadMessages(context)) }
        var memories by remember { mutableStateOf(loadMemories(context)) }
        var isFaixaOwner by remember { mutableStateOf(FaixaVault.isUnlocked(context)) }
        var faixaMemories by remember { mutableStateOf(FaixaVault.loadFaixaMemories(context)) }
        var ownerRules by remember { mutableStateOf(FaixaVault.loadOwnerRules(context)) }
        var showOwnerDialog by remember { mutableStateOf(false) }
        var ownerSessionMsgIds by remember { mutableStateOf(setOf<String>()) }
        var inputText by remember { mutableStateOf("") }
        var selectedMode by remember { mutableStateOf("Conversa") }
        var voiceProfile by remember { mutableStateOf(VoiceProfile.DUO) }
        var isThinking by remember { mutableStateOf(false) }
        var thinkingSeconds by remember { mutableStateOf(0) }
        var loadedModel by remember { mutableStateOf(LunaEngine.currentModelName()) }
        var autoSpeak by remember { mutableStateOf(true) }
        var autoSendNextMic by remember { mutableStateOf(false) }
        var pendingMedia by remember { mutableStateOf<PendingMedia?>(null) }

        var showModelsDialog by remember { mutableStateOf(false) }
        var showMemoryDialog by remember { mutableStateOf(false) }
        var showSettingsDialog by remember { mutableStateOf(false) }
        var showUpdaterDialog by remember { mutableStateOf(false) }
        var showLibraryDialog by remember { mutableStateOf(false) }
        var showGuideDialog by remember { mutableStateOf(false) }
        var brainConfig by remember { mutableStateOf(HybridBrain.loadConfig(context)) }

        var downloadingId by remember { mutableStateOf<String?>(null) }
        var downloadProgress by remember { mutableStateOf(0f) }
        var downloadStatus by remember { mutableStateOf("") }
        var localFiles by remember { mutableStateOf(LunaEngine.localModels(context)) }

        // Estado OrçaFácil Pro integrado
        var orcaTab by remember { mutableStateOf(0) }
        var bizProfile by remember { mutableStateOf(loadBizProfile(context)) }
        var quoteDocs by remember { mutableStateOf(loadQuoteDocs(context)) }

        LaunchedEffect(Unit) {
            if (!LunaEngine.isModelLoaded()) {
                val files = LunaEngine.localModels(context)
                localFiles = files
                val preferred = files.firstOrNull { it.name.contains("gemma", true) } ?: files.firstOrNull()
                if (preferred != null) {
                    val res = LunaEngine.loadModel(preferred)
                    res.onSuccess { loadedModel = it }
                }
            }
        }

        LaunchedEffect(isThinking) {
            if (isThinking) {
                thinkingSeconds = 0
                while (isThinking) {
                    delay(1000)
                    thinkingSeconds++
                }
            }
        }

        LaunchedEffect(messages.size, currentScreen) {
            if (messages.isNotEmpty() && currentScreen == "chat") {
                listState.animateScrollToItem(messages.size - 1)
            }
        }

        fun nowTime(): String = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date())

        fun saveToActiveMemory(fact: String) {
            val clean = fact.trim()
            if (clean.isBlank()) return
            if (isFaixaOwner) {
                if (faixaMemories.none { it.equals(clean, ignoreCase = true) }) {
                    faixaMemories = faixaMemories + clean
                    FaixaVault.saveFaixaMemories(context, faixaMemories)
                }
            } else {
                if (memories.none { it.equals(clean, ignoreCase = true) }) {
                    memories = memories + clean
                    saveMemories(context, memories)
                }
            }
        }

        fun lockOwnerSession() {
            FaixaVault.lock(context)
            isFaixaOwner = false
            faixaMemories = emptyList()
            if (ownerSessionMsgIds.isNotEmpty()) {
                messages = messages.filterNot { it.id in ownerSessionMsgIds }
                saveMessages(context, messages)
                ownerSessionMsgIds = emptySet()
            }
        }

        fun appendMessage(role: String, text: String, mediaLabel: String = "") {
            val msg = ChatMessage(role = role, text = text, time = nowTime(), mediaLabel = mediaLabel)
            if (isFaixaOwner && role != "system") {
                ownerSessionMsgIds = ownerSessionMsgIds + msg.id
            }
            val updated = messages + msg
            messages = updated
            saveMessages(context, updated)
        }

        fun submitPrompt(rawText: String) {
            val media = pendingMedia
            val raw = rawText.trim()
            val text = raw.ifBlank {
                when {
                    media?.isVideo == true -> "Assista e analise este vídeo em detalhes."
                    media != null -> "Olhe esta foto e me ajude com o que aparece nela."
                    else -> ""
                }
            }
            if (text.isBlank() || isThinking) return
            inputText = ""
            pendingMedia = null
            stopSpeaking()

            if (media == null && FaixaVault.matchesOwnerCode(text)) {
                FaixaVault.unlock(context, text, rememberThisDevice = false)
                isFaixaOwner = true
                faixaMemories = FaixaVault.loadFaixaMemories(context)
                ownerRules = FaixaVault.loadOwnerRules(context)
                appendMessage("system", "🔐 Modo Faixa ativado (seu código foi ocultado da tela). Memórias e regras do dono liberadas.")
                return
            }

            if (media == null && (text.equals("!trancar", true) || text.equals("!bloquear", true) || text.equals("!sair", true))) {
                lockOwnerSession()
                appendMessage("system", "🔒 Modo Faixa travado. Papo privado limpo e modo visitante ativo.")
                return
            }

            val explicitMem = if (media == null) FaixaVault.extractExplicitCommandMemory(text) else null
            if (explicitMem != null) {
                saveToActiveMemory(explicitMem)
                appendMessage("system", "💾 Gravado na memória (${if (isFaixaOwner) "Faixa" else "Família"}): $explicitMem")
                return
            }

            if (media == null) {
                FaixaVault.extractNaturalMemory(text)?.let { saveToActiveMemory(it) }
            }

            val mLabel = media?.let { (if (it.isVideo) "🎬 " else "🖼️ ") + it.name } ?: ""
            appendMessage("user", text, mLabel)

            val online = FaixaVault.isInternetAvailable(context)
            if (!online && FaixaVault.needsLiveInternet(text)) {
                appendMessage("system", "⚠️ [SEM INTERNET] O celular está offline agora. Não consigo varrer ou buscar na internet sem conexão.")
                return
            }

            isThinking = true

            scope.launch {
                val history = messages.dropLast(1)
                    .filter { it.role == "user" || it.role == "assistant" }
                    .map { it.role to it.text }
                val activeMems = if (isFaixaOwner) faixaMemories else memories
                val guardedMode = FaixaVault.buildModeDirective(selectedMode, isFaixaOwner, ownerRules, online)
                val promptWithHistory = if (media == null) FaixaVault.attachHistory(history, text) else text

                val reply = HybridBrain.generateReplyHybrid(
                    context = context,
                    config = brainConfig,
                    userPrompt = promptWithHistory,
                    mode = guardedMode,
                    memoriesText = activeMems.takeLast(10).joinToString(" | "),
                    mediaMimeType = media?.mimeType,
                    mediaBase64 = media?.base64Data,
                    offlineFallback = {
                        LunaEngine.generateReply(
                            userMessage = text,
                            mode = selectedMode,
                            recentHistory = history,
                            memories = activeMems
                        ).map { "🤖 [Offline Local • Sem internet]\n\n$it" }
                    }
                )
                isThinking = false
                reply.onSuccess { rawAnswer ->
                    val (cleanAns, autoFacts) = FaixaVault.extractModelMemoryTags(rawAnswer)
                    autoFacts.forEach { saveToActiveMemory(it) }
                    val tagged = when {
                        cleanAns.startsWith("🤖") -> cleanAns
                        !online || brainConfig.mode == EngineMode.OFFLINE || brainConfig.mode == EngineMode.OLLAMA ->
                            "🤖 [Local/Offline • Sem internet]\n\n$cleanAns"
                        else -> "$cleanAns\n\n🌐 [Gemini Online]"
                    }
                    appendMessage("assistant", tagged)
                    if (autoSpeak) {
                        speakMessage(cleanAns, voiceProfile)
                    }
                }.onFailure { err ->
                    appendMessage("system", err.message ?: "Erro ao gerar resposta.")
                }
            }
        }

        val micLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val shouldSend = autoSendNextMic
            autoSendNextMic = false
            if (result.resultCode == Activity.RESULT_OK) {
                val spoken = result.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                if (!spoken.isNullOrBlank()) {
                    if (shouldSend) {
                        currentScreen = "chat"
                        submitPrompt(spoken)
                    } else {
                        inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
                    }
                }
            }
        }

        fun launchVoiceInput(autoSend: Boolean) {
            try {
                autoSendNextMic = autoSend
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale com o Alababa IA")
                }
                micLauncher.launch(intent)
            } catch (_: Exception) {
                autoSendNextMic = false
                Toast.makeText(context, "Ditado de voz indisponível neste aparelho.", Toast.LENGTH_SHORT).show()
            }
        }

        val ggufPickerLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    Toast.makeText(context, "Importando modelo...", Toast.LENGTH_SHORT).show()
                    val res = LunaEngine.importLocalGguf(context, uri)
                    res.onSuccess { file ->
                        localFiles = LunaEngine.localModels(context)
                        val loadRes = LunaEngine.loadModel(file)
                        loadRes.onSuccess { loadedModel = it }
                        Toast.makeText(context, "Pronto: ${file.name}", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, "Erro: ${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        val mediaPickerLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                scope.launch {
                    val res = readPendingMedia(context, uri)
                    res.onSuccess { pm ->
                        pendingMedia = pm
                        Toast.makeText(context, "Anexado: ${pm.name}", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Erro ao abrir mídia", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        fun shareQuotePdf(doc: QuoteDoc) {
            try {
                val pdfFile = PdfGenerator.generatePdf(context, bizProfile, doc)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
                val label = if (doc.type == "RECIBO") "Recibo" else "Orçamento"
                val msg = "Olá ${doc.clientName}! Segue o $label #${String.format(Locale.US, "%04d", doc.number)} no valor de ${PdfGenerator.formatBrl(doc.grandTotal)}."
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, msg)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Enviar PDF no WhatsApp"))
            } catch (t: Throwable) {
                Toast.makeText(context, "Erro ao gerar PDF: ${t.message}", Toast.LENGTH_LONG).show()
            }
        }

        when (currentScreen) {
            "home" -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgDark)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    if (panelBitmap != null) {
                        Image(
                            bitmap = panelBitmap,
                            contentDescription = "Alababa IA Painel",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("🐦‍🔥", fontSize = 56.sp)
                            Spacer(Modifier.height(10.dp))
                            Text("ALABABA IA 2.1", color = PhoenixGold, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                            Text("CRIADO POR FAIXA", color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // BARRA SUPERIOR DO PAINEL COM ORÇAFÁCIL + CÉREBROS + VOZ + CHAT
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.70f))
                                .border(1.dp, if (loadedModel != null) PhoenixGold else NeonRose, RoundedCornerShape(10.dp))
                                .clickable {
                                    localFiles = LunaEngine.localModels(context)
                                    showModelsDialog = true
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = HybridBrain.chipLabel(brainConfig, loadedModel),
                                color = if (loadedModel != null) PhoenixGold else TextMain,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF0A2416).copy(alpha = 0.90f))
                                    .border(1.dp, Emerald, RoundedCornerShape(10.dp))
                                    .clickable {
                                        stopSpeaking()
                                        currentScreen = "orca"
                                    }
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                            ) {
                                Text("📄 OrçaFácil", color = Emerald, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.70f))
                                    .border(1.dp, BorderDim, RoundedCornerShape(10.dp))
                                    .clickable { showUpdaterDialog = true }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("🔄", fontSize = 12.sp)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.70f))
                                    .border(1.dp, BorderDim, RoundedCornerShape(10.dp))
                                    .clickable {
                                        refreshPtVoices()
                                        showSettingsDialog = true
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("⚙️", fontSize = 12.sp)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.75f))
                                    .border(1.dp, EmberOrange, RoundedCornerShape(10.dp))
                                    .clickable { currentScreen = "chat" }
                                    .padding(horizontal = 9.dp, vertical = 6.dp)
                            ) {
                                Text("💬 Chat", color = PhoenixGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // 4 OPÇÕES CLICÁVEIS EMBAIXO SOBRE A ARTE
                    Column(modifier = Modifier.fillMaxSize()) {
                        Spacer(Modifier.weight(0.75f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.25f)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PainelHotspot(
                                fallbackTitle = if (panelBitmap == null) "📚 Biblioteca" else "",
                                accent = NeonCyan,
                                modifier = Modifier.weight(1f)
                            ) {
                                showLibraryDialog = true
                            }

                            PainelHotspot(
                                fallbackTitle = if (panelBitmap == null) "👓 Voz Noct" else "",
                                accent = NeonCyan,
                                isSelected = voiceProfile == VoiceProfile.NOCT,
                                modifier = Modifier.weight(1f)
                            ) {
                                voiceProfile = VoiceProfile.NOCT
                                speakMessage("Noct na área, Faixa. Pode mandar.", VoiceProfile.NOCT)
                                currentScreen = "chat"
                            }

                            PainelHotspot(
                                fallbackTitle = if (panelBitmap == null) "🌙 Voz Luna" else "",
                                accent = NeonRose,
                                isSelected = voiceProfile == VoiceProfile.LUNA,
                                modifier = Modifier.weight(1f)
                            ) {
                                voiceProfile = VoiceProfile.LUNA
                                speakMessage("Oi Faixa, Luna aqui. Tudo tranquilo?", VoiceProfile.LUNA)
                                currentScreen = "chat"
                            }

                            PainelHotspot(
                                fallbackTitle = if (panelBitmap == null) "🎙️ Microfone" else "",
                                accent = PhoenixGold,
                                modifier = Modifier.weight(1f)
                            ) {
                                launchVoiceInput(autoSend = true)
                            }
                        }
                    }
                }
            }

            "orca" -> {
                var docType by remember { mutableStateOf("ORCAMENTO") }
                var clientName by remember { mutableStateOf("") }
                var clientPhone by remember { mutableStateOf("") }
                var discountStr by remember { mutableStateOf("") }
                var notesStr by remember { mutableStateOf("") }
                var itemDesc by remember { mutableStateOf("") }
                var itemQty by remember { mutableStateOf("1") }
                var itemPrice by remember { mutableStateOf("") }
                var itemsList by remember { mutableStateOf<List<QuoteItem>>(emptyList()) }

                val subtotal = itemsList.sumOf { it.total }
                val discount = discountStr.replace(",", ".").toDoubleOrNull() ?: 0.0
                val grandTotal = (subtotal - discount).coerceAtLeast(0.0)

                Scaffold(
                    containerColor = BgDark,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgDark)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(EmeraldCard)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("ORÇAFÁCIL PRO", color = Emerald, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(
                                        text = bizProfile.name.ifBlank { "Configure sua empresa na aba Empresa" },
                                        color = TextDim,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    HeaderChip("🏠 Painel") { currentScreen = "home" }
                                    HeaderChip("💬 IA") { currentScreen = "chat" }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OrcaTabPill("➕ Novo PDF", orcaTab == 0, Modifier.weight(1f)) { orcaTab = 0 }
                                OrcaTabPill("📋 Histórico", orcaTab == 1, Modifier.weight(1f)) { orcaTab = 1 }
                                OrcaTabPill("🏢 Empresa", orcaTab == 2, Modifier.weight(1f)) { orcaTab = 2 }
                            }
                        }

                        Box(Modifier.fillMaxWidth().height(1.dp).background(BorderDim))

                        when (orcaTab) {
                            0 -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OrcaTypeButton("📄 Orçamento", docType == "ORCAMENTO", Modifier.weight(1f)) { docType = "ORCAMENTO" }
                                        OrcaTypeButton("✅ Recibo Pago", docType == "RECIBO", Modifier.weight(1f)) { docType = "RECIBO" }
                                    }

                                    OrcaField(clientName, { clientName = it }, "Nome do cliente *")
                                    OrcaField(clientPhone, { clientPhone = it }, "WhatsApp do cliente (opcional)", KeyboardType.Phone)

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(EmeraldCard)
                                            .border(1.dp, Color(0xFF21352A), RoundedCornerShape(12.dp))
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text("Adicionar Serviço / Produto", color = PhoenixGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        OrcaField(itemDesc, { itemDesc = it }, "Ex: Troca de fiação / Corte + Barba")
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OrcaField(itemQty, { itemQty = it }, "Qtd", KeyboardType.Decimal, Modifier.weight(0.35f))
                                            OrcaField(itemPrice, { itemPrice = it }, "Valor unitário R$", KeyboardType.Decimal, Modifier.weight(0.65f))
                                        }
                                        Button(
                                            onClick = {
                                                val q = itemQty.replace(",", ".").toDoubleOrNull() ?: 1.0
                                                val p = itemPrice.replace(",", ".").toDoubleOrNull() ?: 0.0
                                                if (itemDesc.isBlank() || p <= 0.0) {
                                                    Toast.makeText(context, "Preencha descrição e valor.", Toast.LENGTH_SHORT).show()
                                                    return@Button
                                                }
                                                itemsList = itemsList + QuoteItem(itemDesc.trim(), q, p)
                                                itemDesc = ""
                                                itemQty = "1"
                                                itemPrice = ""
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = PhoenixGold),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("+ Adicionar Item", color = Color.Black, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    if (itemsList.isNotEmpty()) {
                                        itemsList.forEachIndexed { idx, item ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(EmeraldCard)
                                                    .border(1.dp, Color(0xFF21352A), RoundedCornerShape(10.dp))
                                                    .padding(10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(item.description, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                    Text("${item.qty}x ${PdfGenerator.formatBrl(item.unitPrice)} = ${PdfGenerator.formatBrl(item.total)}", color = Emerald, fontSize = 12.sp)
                                                }
                                                Text(
                                                    "✕",
                                                    color = NeonRose,
                                                    fontSize = 16.sp,
                                                    modifier = Modifier.clickable {
                                                        itemsList = itemsList.toMutableList().apply { removeAt(idx) }
                                                    }.padding(8.dp)
                                                )
                                            }
                                        }
                                    }

                                    OrcaField(discountStr, { discountStr = it }, "Desconto R$ (opcional)", KeyboardType.Decimal)
                                    OrcaField(notesStr, { notesStr = it }, "Observações / Prazo / Garantia")

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(EmeraldCard)
                                            .border(1.dp, Emerald, RoundedCornerShape(12.dp))
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("TOTAL FINAL", color = TextDim, fontWeight = FontWeight.Bold)
                                        Text(PdfGenerator.formatBrl(grandTotal), color = Emerald, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                                    }

                                    Button(
                                        onClick = {
                                            if (itemsList.isEmpty()) {
                                                Toast.makeText(context, "Adicione pelo menos 1 item.", Toast.LENGTH_SHORT).show()
                                                return@Button
                                            }
                                            val nextNum = (quoteDocs.maxOfOrNull { it.number } ?: 0) + 1
                                            val dateStr = SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).format(Date())
                                            val newDoc = QuoteDoc(
                                                id = UUID.randomUUID().toString(),
                                                number = nextNum,
                                                type = docType,
                                                date = dateStr,
                                                clientName = clientName.ifBlank { "Cliente" },
                                                clientPhone = clientPhone.trim(),
                                                items = itemsList,
                                                discount = discount,
                                                notes = notesStr.trim()
                                            )
                                            val updated = listOf(newDoc) + quoteDocs
                                            quoteDocs = updated
                                            saveQuoteDocs(context, updated)
                                            shareQuotePdf(newDoc)
                                            clientName = ""
                                            clientPhone = ""
                                            discountStr = ""
                                            notesStr = ""
                                            itemsList = emptyList()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Emerald),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth().height(52.dp)
                                    ) {
                                        Text("📄 GERAR PDF E ENVIAR NO WHATSAPP", color = Color.Black, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }

                            1 -> {
                                val totalRecibos = quoteDocs.filter { it.type == "RECIBO" }.sumOf { it.grandTotal }
                                val totalOrc = quoteDocs.filter { it.type == "ORCAMENTO" }.sumOf { it.grandTotal }

                                Column(
                                    modifier = Modifier.fillMaxSize().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OrcaSummaryBox("Recebido (Recibos)", PdfGenerator.formatBrl(totalRecibos), Emerald, Modifier.weight(1f))
                                        OrcaSummaryBox("Em Orçamentos", PdfGenerator.formatBrl(totalOrc), PhoenixGold, Modifier.weight(1f))
                                    }

                                    if (quoteDocs.isEmpty()) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text("Nenhum documento gerado ainda.", color = TextDim)
                                        }
                                    } else {
                                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(quoteDocs, key = { it.id }) { d ->
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(EmeraldCard)
                                                        .border(1.dp, Color(0xFF21352A), RoundedCornerShape(12.dp))
                                                        .padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                        Text(
                                                            "${if (d.type == "RECIBO") "✅ RECIBO" else "📄 ORÇAMENTO"} #${String.format(Locale.US, "%04d", d.number)}",
                                                            color = if (d.type == "RECIBO") Emerald else PhoenixGold,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 12.sp
                                                        )
                                                        Text(d.date, color = TextDim, fontSize = 11.sp)
                                                    }
                                                    Text("${d.clientName} • ${PdfGenerator.formatBrl(d.grandTotal)}", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        Button(
                                                            onClick = { shareQuotePdf(d) },
                                                            colors = ButtonDefaults.buttonColors(containerColor = Emerald),
                                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                                        ) {
                                                            Text("Enviar PDF", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                        }
                                                        if (d.type == "ORCAMENTO") {
                                                            OutlinedButton(
                                                                onClick = {
                                                                    val updated = quoteDocs.map {
                                                                        if (it.id == d.id) it.copy(type = "RECIBO") else it
                                                                    }
                                                                    quoteDocs = updated
                                                                    saveQuoteDocs(context, updated)
                                                                },
                                                                border = BorderStroke(1.dp, PhoenixGold)
                                                            ) {
                                                                Text("Virar Recibo", color = PhoenixGold, fontSize = 12.sp)
                                                            }
                                                        }
                                                        OutlinedButton(
                                                            onClick = {
                                                                val updated = quoteDocs.filterNot { it.id == d.id }
                                                                quoteDocs = updated
                                                                saveQuoteDocs(context, updated)
                                                            },
                                                            border = BorderStroke(1.dp, NeonRose)
                                                        ) {
                                                            Text("Apagar", color = NeonRose, fontSize = 12.sp)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            else -> {
                                var bizName by remember { mutableStateOf(bizProfile.name) }
                                var bizPhone by remember { mutableStateOf(bizProfile.phone) }
                                var bizPix by remember { mutableStateOf(bizProfile.pixKey) }
                                var bizDays by remember { mutableStateOf(bizProfile.validityDays) }
                                var bizFooter by remember { mutableStateOf(bizProfile.footerNote) }

                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("Dados que saem no PDF do cliente:", color = PhoenixGold, fontWeight = FontWeight.Bold)
                                    OrcaField(bizName, { bizName = it }, "Nome da sua empresa ou seu nome")
                                    OrcaField(bizPhone, { bizPhone = it }, "Seu WhatsApp", KeyboardType.Phone)
                                    OrcaField(bizPix, { bizPix = it }, "Sua Chave Pix (aparece no PDF)")
                                    OrcaField(bizDays, { bizDays = it }, "Validade padrão (dias)", KeyboardType.Number)
                                    OrcaField(bizFooter, { bizFooter = it }, "Garantia / Mensagem padrão")

                                    Button(
                                        onClick = {
                                            val next = BusinessProfile(bizName.trim(), bizPhone.trim(), bizPix.trim(), bizDays.trim(), bizFooter.trim())
                                            bizProfile = next
                                            saveBizProfile(context, next)
                                            Toast.makeText(context, "Dados salvos!", Toast.LENGTH_SHORT).show()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Emerald),
                                        modifier = Modifier.fillMaxWidth().height(48.dp)
                                    ) {
                                        Text("SALVAR DADOS DA EMPRESA", color = Color.Black, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                Scaffold(
                    containerColor = BgDark,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgDark)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .imePadding()
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        if (panelBitmap != null) {
                            Image(
                                bitmap = panelBitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(0.11f)
                            )
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceDark.copy(alpha = 0.94f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("🐦‍🔥", fontSize = 22.sp)
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = "ALABABA IA",
                                                color = PhoenixGold,
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = 1.5.sp,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Criado por Faixa • Pique RJ",
                                                color = TextDim,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CardDark)
                                            .border(
                                                1.dp,
                                                if (loadedModel != null) EmberOrange else BorderDim,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = if (loadedModel != null) "● Offline OK" else "○ Sem cérebro",
                                            color = if (loadedModel != null) PhoenixGold else TextDim,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HeaderChip("🏠 Painel") {
                                        stopSpeaking()
                                        currentScreen = "home"
                                    }
                                    HeaderChip("📄 OrçaFácil", Emerald) {
                                        stopSpeaking()
                                        currentScreen = "orca"
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                LunaEngine.unloadModel()
                                                loadedModel = null
                                                Toast.makeText(context, "RAM liberada", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        enabled = loadedModel != null && !isThinking,
                                        border = BorderStroke(1.dp, if (loadedModel != null) NeonRose else BorderDim),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Text(
                                            "Liberar RAM",
                                            color = if (loadedModel != null) NeonRose else TextDim,
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    }
                                    HeaderChip("📚 Biblioteca") { showLibraryDialog = true }
                                    HeaderChip("🤖 Cérebros") {
                                        localFiles = LunaEngine.localModels(context)
                                        showModelsDialog = true
                                    }
                                    HeaderChip(if (isFaixaOwner) "🔓 Faixa" else "🔐 Código") {
                                        showOwnerDialog = true
                                    }
                                    HeaderChip("🧠 ${if (isFaixaOwner) faixaMemories.size else memories.size}") {
                                        if (isFaixaOwner) showOwnerDialog = true else showMemoryDialog = true
                                    }
                                    HeaderChip("💾 Backup") { shareBackup(context, messages, if (isFaixaOwner) faixaMemories else memories) }
                                    HeaderChip("⚙️ Voz") {
                                        refreshPtVoices()
                                        showSettingsDialog = true
                                    }
                                    HeaderChip("🗑️") {
                                        stopSpeaking()
                                        messages = emptyList()
                                        saveMessages(context, emptyList())
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    VoiceProfile.entries.forEach { profile ->
                                        val active = voiceProfile == profile
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (active) CardDark else BgDark)
                                                .border(
                                                    1.dp,
                                                    if (active) PhoenixGold else BorderDim,
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .clickable { voiceProfile = profile }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = profile.label,
                                                color = if (active) PhoenixGold else TextDim,
                                                fontSize = 12.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    if (isSpeakingState) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(NeonRose.copy(alpha = 0.2f))
                                                .border(1.dp, NeonRose, RoundedCornerShape(10.dp))
                                                .clickable { stopSpeaking() }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text("⏹️ Parar Voz", color = NeonRose, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf("Conversa", "Biblioteca", "Bússola", "Olho Crítico", "Projetos").forEach { mode ->
                                        val active = selectedMode == mode
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (active) EmberOrange.copy(alpha = 0.22f) else BgDark)
                                                .border(
                                                    1.dp,
                                                    if (active) EmberOrange else BorderDim,
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .clickable { selectedMode = mode }
                                                .padding(horizontal = 12.dp, vertical = 7.dp)
                                        ) {
                                            Text(
                                                text = mode,
                                                color = if (active) PhoenixGold else TextDim,
                                                fontSize = 12.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    HeaderChip("🔎 Pesquisar Web") {
                                        if (inputText.isNotBlank()) submitPrompt("Pesquise no Google agora e traga dados atualizados com fontes: $inputText")
                                        else inputText = "Pesquise na internet agora sobre: "
                                    }
                                    HeaderChip("🔗 Ler Link") {
                                        if (inputText.contains("http", true)) submitPrompt("Leia este link completo e resuma os pontos principais:\n$inputText")
                                        else inputText = "Leia e resuma este link: "
                                    }
                                    HeaderChip("📎 Foto/Vídeo") {
                                        mediaPickerLauncher.launch(arrayOf("image/*", "video/*"))
                                    }
                                    HeaderChip("📝 Resumir") {
                                        if (inputText.isNotBlank()) submitPrompt("Resuma em pontos curtos e claros:\n$inputText")
                                        else inputText = "Resuma isso para mim: "
                                    }
                                    HeaderChip("🧠 !lembrar") {
                                        if (inputText.isNotBlank()) submitPrompt("!lembrar $inputText")
                                        else inputText = "!lembrar "
                                    }
                                }
                            }

                            Box(Modifier.fillMaxWidth().height(1.dp).background(BorderDim))

                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp),
                                contentPadding = PaddingValues(vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (messages.isEmpty()) {
                                    item {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 28.dp, horizontal = 12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text("🐦‍🔥 Alababa IA 2.1 Pronto", color = PhoenixGold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = if (loadedModel != null) {
                                                    "Modo: $selectedMode • Cérebro: $loadedModel"
                                                } else {
                                                    "Toque em 🤖 Cérebros para baixar o Gemma 3 1B."
                                                },
                                                color = TextDim,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }

                                items(messages, key = { it.id }) { msg ->
                                    val isUser = msg.role == "user"
                                    val isSystem = msg.role == "system"
                                    val bubbleColor = when {
                                        isUser -> Color(0xFF251420).copy(alpha = 0.92f)
                                        isSystem -> Color(0xFF231B10).copy(alpha = 0.92f)
                                        else -> CardDark.copy(alpha = 0.92f)
                                    }
                                    val borderColor = when {
                                        isUser -> NeonRose
                                        isSystem -> PhoenixGold
                                        else -> EmberOrange
                                    }

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .widthIn(max = 330.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(bubbleColor)
                                                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = when {
                                                        isUser -> "${if (isFaixaOwner) "FAIXA ✓" else "FAMÍLIA"} • ${msg.time}"
                                                        isSystem -> "SISTEMA • ${msg.time}"
                                                        else -> "ALABABA 2.1 • ${msg.time}"
                                                    },
                                                    color = borderColor,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    if (msg.role == "assistant") {
                                                        Text(
                                                            text = "🔊 Ouvir",
                                                            color = PhoenixGold,
                                                            fontSize = 11.sp,
                                                            modifier = Modifier.clickable {
                                                                speakMessage(msg.text, voiceProfile)
                                                            }
                                                        )
                                                    }
                                                    if (msg.role != "system") {
                                                        Text(
                                                            text = "💾 Gravar",
                                                            color = Emerald,
                                                            fontSize = 11.sp,
                                                            modifier = Modifier.clickable {
                                                                saveToActiveMemory(msg.text.take(220))
                                                                Toast.makeText(context, "Gravado na memória!", Toast.LENGTH_SHORT).show()
                                                            }
                                                        )
                                                    }
                                                    if (msg.role != "system") {
                                                        Text(
                                                            text = "📤 Enviar",
                                                            color = Emerald,
                                                            fontSize = 11.sp,
                                                            modifier = Modifier.clickable {
                                                                sharePlainText(context, msg.text)
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                            if (msg.mediaLabel.isNotBlank()) {
                                                Text(
                                                    text = msg.mediaLabel,
                                                    color = NeonCyan,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                            Text(
                                                text = msg.text,
                                                color = TextMain,
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp
                                            )
                                            val links = extractLinks(msg.text)
                                            if (links.isNotEmpty()) {
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    links.forEach { link ->
                                                        Text(
                                                            text = "🔗 Abrir: ${link.removePrefix("https://").removePrefix("http://").take(38)}",
                                                            color = NeonCyan,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(8.dp))
                                                                .background(Color(0xFF0E2233))
                                                                .border(1.dp, NeonCyan.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                                                .clickable { openExternalUrl(context, link) }
                                                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (isThinking) {
                                    item {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(CardDark)
                                                .border(1.dp, EmberOrange, RoundedCornerShape(12.dp))
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = PhoenixGold,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "Pensando offline (${thinkingSeconds}s)...",
                                                color = PhoenixGold,
                                                fontSize = 13.sp
                                            )
                                        }
                                    }
                                }
                            }

                            Box(Modifier.fillMaxWidth().height(1.dp).background(BorderDim))

                            if (pendingMedia != null) {
                                val pm = pendingMedia!!
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(Color(0xFF10202A))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${if (pm.isVideo) "🎬" else "🖼️"} ${pm.name}",
                                        color = NeonCyan,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "✕ Remover",
                                        color = NeonRose,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clickable { pendingMedia = null }
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceDark.copy(alpha = 0.96f))
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(onClick = { mediaPickerLauncher.launch(arrayOf("image/*", "video/*")) }) {
                                    Text("📎", fontSize = 20.sp)
                                }
                                IconButton(onClick = { launchVoiceInput(autoSend = false) }) {
                                    Text("🎙️", fontSize = 20.sp)
                                }

                                OutlinedTextField(
                                    value = inputText,
                                    onValueChange = { inputText = it },
                                    placeholder = {
                                        Text("Escreva para o Alababa IA...", color = TextDim, fontSize = 14.sp)
                                    },
                                    maxLines = 4,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = EmberOrange,
                                        unfocusedBorderColor = BorderDim,
                                        focusedTextColor = TextMain,
                                        unfocusedTextColor = TextMain,
                                        cursorColor = PhoenixGold
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )

                                Button(
                                    onClick = { submitPrompt(inputText) },
                                    enabled = !isThinking && (inputText.isNotBlank() || pendingMedia != null),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = EmberOrange,
                                        disabledContainerColor = BorderDim
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                                ) {
                                    Text("➤", color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showOwnerDialog) {
            FaixaOwnerDialog(
                isOwner = isFaixaOwner,
                faixaMemories = faixaMemories,
                ownerRules = ownerRules,
                onDismiss = { showOwnerDialog = false },
                onUnlocked = { mems, rules ->
                    isFaixaOwner = true
                    faixaMemories = mems
                    ownerRules = rules
                },
                onLocked = { lockOwnerSession() },
                onSaveRules = { ownerRules = it },
                onSaveMemories = { faixaMemories = it }
            )
        }

        if (showLibraryDialog) {
            LibraryDialog(
                onDismiss = { showLibraryDialog = false },
                onSendToChat = { txt ->
                    inputText = if (txt.endsWith(":")) "$txt " else txt
                    currentScreen = "chat"
                    showLibraryDialog = false
                },
                onRunNow = { txt ->
                    currentScreen = "chat"
                    showLibraryDialog = false
                    submitPrompt(txt)
                }
            )
        }

        if (showGuideDialog) {
            FamilyGuideDialog(
                onDismiss = { showGuideDialog = false },
                onOpenEngine = {
                    showGuideDialog = false
                    showModelsDialog = true
                }
            )
        }

        if (showModelsDialog) {
            Dialog(onDismissRequest = { if (downloadingId == null) showModelsDialog = false }) {
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmberOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HybridEnginePanel(
                            config = brainConfig,
                            onConfigChanged = { brainConfig = it },
                            onOpenLibrary = {
                                showModelsDialog = false
                                showLibraryDialog = true
                            },
                            onOpenGuide = {
                                showModelsDialog = false
                                showGuideDialog = true
                            }
                        )

                        Text("🤖 Cérebros Offline", color = PhoenixGold, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (loadedModel != null) "Ativo agora: $loadedModel" else "Nenhum cérebro carregado na RAM.",
                            color = TextDim,
                            fontSize = 12.sp
                        )

                        LunaEngine.presets.forEach { preset ->
                            val file = File(LunaEngine.modelsDir(context), preset.fileName)
                            val exists = file.exists() && file.length() > 10_000_000L
                            val isThisLoaded = loadedModel == preset.fileName
                            val isDownloadingThis = downloadingId == preset.id

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardDark)
                                    .border(1.dp, if (isThisLoaded) PhoenixGold else BorderDim, RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("${preset.name} (${preset.sizeLabel})", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(preset.desc, color = TextDim, fontSize = 12.sp)

                                if (isDownloadingThis) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(BorderDim)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(downloadProgress)
                                                .fillMaxHeight()
                                                .background(EmberOrange)
                                        )
                                    }
                                    Text(downloadStatus, color = PhoenixGold, fontSize = 11.sp)
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!exists) {
                                        Button(
                                            enabled = downloadingId == null,
                                            onClick = {
                                                downloadingId = preset.id
                                                downloadProgress = 0f
                                                downloadStatus = "Conectando..."
                                                scope.launch {
                                                    val res = LunaEngine.downloadModel(context, preset) { pct, lbl ->
                                                        downloadProgress = pct
                                                        downloadStatus = lbl
                                                    }
                                                    downloadingId = null
                                                    localFiles = LunaEngine.localModels(context)
                                                    res.onSuccess { downloaded ->
                                                        val loadRes = LunaEngine.loadModel(downloaded)
                                                        loadRes.onSuccess { loadedModel = it }
                                                        Toast.makeText(context, "Pronto: ${downloaded.name}", Toast.LENGTH_SHORT).show()
                                                    }.onFailure { err ->
                                                        Toast.makeText(context, "Falha: ${err.message}", Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = EmberOrange)
                                        ) {
                                            Text("Baixar", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    } else {
                                        Button(
                                            enabled = !isThisLoaded && downloadingId == null,
                                            onClick = {
                                                scope.launch {
                                                    val res = LunaEngine.loadModel(file)
                                                    res.onSuccess {
                                                        loadedModel = it
                                                        Toast.makeText(context, "Carregado!", Toast.LENGTH_SHORT).show()
                                                    }.onFailure { err ->
                                                        Toast.makeText(context, "Erro: ${err.message}", Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = PhoenixGold)
                                        ) {
                                            Text(if (isThisLoaded) "Em uso" else "Carregar", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                        OutlinedButton(
                                            enabled = downloadingId == null,
                                            onClick = {
                                                scope.launch {
                                                    if (isThisLoaded) {
                                                        LunaEngine.unloadModel()
                                                        loadedModel = null
                                                    }
                                                    file.delete()
                                                    localFiles = LunaEngine.localModels(context)
                                                }
                                            },
                                            border = BorderStroke(1.dp, NeonRose)
                                        ) {
                                            Text("Apagar", color = NeonRose, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }

                        val customFiles = localFiles.filter { f -> LunaEngine.presets.none { it.fileName == f.name } }
                        customFiles.forEach { file ->
                            val isLoaded = loadedModel == file.name
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardDark)
                                    .border(1.dp, if (isLoaded) PhoenixGold else BorderDim, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(file.name, color = TextMain, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    scope.launch {
                                        LunaEngine.loadModel(file).onSuccess { loadedModel = it }
                                    }
                                }) {
                                    Text(if (isLoaded) "Em uso" else "Usar", color = PhoenixGold)
                                }
                            }
                        }

                        OutlinedButton(
                            enabled = downloadingId == null,
                            onClick = { ggufPickerLauncher.launch(arrayOf("*/*")) },
                            border = BorderStroke(1.dp, BorderDim),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📂 Importar .gguf do celular", color = TextMain, fontSize = 12.sp)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(enabled = downloadingId == null, onClick = { showModelsDialog = false }) {
                                Text("Fechar", color = PhoenixGold)
                            }
                        }
                    }
                }
            }
        }

        if (showMemoryDialog) {
            Dialog(onDismissRequest = { showMemoryDialog = false }) {
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmberOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("🧠 Memórias Salvas (${memories.size})", color = PhoenixGold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Dica: mande '!lembrar algum fato' no chat para guardar.", color = TextDim, fontSize = 12.sp)
                        if (memories.isEmpty()) {
                            Text("Nenhuma memória guardada ainda.", color = TextDim, fontSize = 13.sp)
                        } else {
                            memories.forEachIndexed { idx, mem ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CardDark)
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(mem, color = TextMain, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    Text(
                                        "✕",
                                        color = NeonRose,
                                        modifier = Modifier.clickable {
                                            val next = memories.toMutableList().apply { removeAt(idx) }
                                            memories = next
                                            saveMemories(context, next)
                                        }.padding(start = 8.dp)
                                    )
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { showMemoryDialog = false }) {
                                Text("Fechar", color = PhoenixGold)
                            }
                        }
                    }
                }
            }
        }

        if (showUpdaterDialog) {
            SelfUpdateDialog("aprigioromulo12-hash/luna_android-00_48", "alababa_latest.apk", "app/src/main/java/com/faixa/luna0048/HybridBrain.kt", brainConfig.geminiKey) { showUpdaterDialog = false }
        }
        if (showSettingsDialog) {
            Dialog(onDismissRequest = { showSettingsDialog = false }) {
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmberOrange),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .padding(16.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("⚙️ Ajustar Vozes (Luna & Noct)", color = PhoenixGold, fontSize = 16.sp, fontWeight = FontWeight.Bold)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Falar respostas automaticamente", color = TextMain, fontSize = 13.sp)
                            Switch(checked = autoSpeak, onCheckedChange = { autoSpeak = it })
                        }

                        Text("Tom da Luna (${String.format(Locale.US, "%.2f", lunaPitch)})", color = TextDim, fontSize = 12.sp)
                        Slider(value = lunaPitch, onValueChange = { lunaPitch = it }, valueRange = 0.85f..1.18f)

                        Text("Tom do Noct (${String.format(Locale.US, "%.2f", noctPitch)})", color = TextDim, fontSize = 12.sp)
                        Slider(value = noctPitch, onValueChange = { noctPitch = it }, valueRange = 0.78f..1.10f)

                        Text("Velocidade (${String.format(Locale.US, "%.2f", speechRate)}x)", color = TextDim, fontSize = 12.sp)
                        Slider(value = speechRate, onValueChange = { speechRate = it }, valueRange = 0.85f..1.30f)

                        if (availablePtVoices.isNotEmpty()) {
                            Text("Voz da 🌙 Luna (toque para escolher):", color = PhoenixGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            availablePtVoices.take(8).forEachIndexed { idx, v ->
                                val active = v.name == selectedLunaVoiceName
                                Text(
                                    text = "${if (active) "●" else "○"} Voz PT #${idx + 1} (${v.locale.country})",
                                    color = if (active) PhoenixGold else TextMain,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (active) CardDark else Color.Transparent)
                                        .clickable { selectedLunaVoiceName = v.name }
                                        .padding(6.dp)
                                )
                            }

                            Text("Voz do 👓 Noct (toque para escolher):", color = EmberOrange, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            availablePtVoices.take(8).forEachIndexed { idx, v ->
                                val active = v.name == selectedNoctVoiceName
                                Text(
                                    text = "${if (active) "●" else "○"} Voz PT #${idx + 1} (${v.locale.country})",
                                    color = if (active) EmberOrange else TextMain,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (active) CardDark else Color.Transparent)
                                        .clickable { selectedNoctVoiceName = v.name }
                                        .padding(6.dp)
                                )
                            }
                        } else {
                            Text("Usando voz padrão PT-BR do aparelho.", color = TextDim, fontSize = 12.sp)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            OutlinedButton(
                                onClick = {
                                    speakMessage("Oi Faixa, aqui é a Luna no pique do Rio. E aqui é o Noct, tudo na paz por aí.", VoiceProfile.DUO)
                                },
                                border = BorderStroke(1.dp, PhoenixGold)
                            ) {
                                Text("🔊 Testar Voz", color = PhoenixGold, fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    saveVoicePrefs()
                                    showSettingsDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EmberOrange)
                            ) {
                                Text("Salvar", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun PainelHotspot(
        fallbackTitle: String,
        accent: Color,
        isSelected: Boolean = false,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        Box(
            modifier = modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .then(
                    if (isSelected) {
                        Modifier.border(2.dp, accent, RoundedCornerShape(12.dp))
                    } else {
                        Modifier
                    }
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (fallbackTitle.isNotBlank()) {
                Text(fallbackTitle, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    @Composable
    private fun HeaderChip(label: String, textColor: Color = TextMain, onClick: () -> Unit) {
        Box(
            modifier = Modifier
                .height(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CardDark)
                .border(1.dp, BorderDim, RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = textColor, fontSize = 12.sp, maxLines = 1)
        }
    }

    @Composable
    private fun OrcaTabPill(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) Emerald.copy(alpha = 0.16f) else BgDark)
                .border(1.dp, if (active) Emerald else Color(0xFF21352A), RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = if (active) Emerald else TextDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }

    @Composable
    private fun OrcaTypeButton(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) PhoenixGold.copy(alpha = 0.18f) else EmeraldCard)
                .border(1.dp, if (active) PhoenixGold else Color(0xFF21352A), RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = if (active) PhoenixGold else TextDim, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }

    @Composable
    private fun OrcaSummaryBox(title: String, value: String, color: Color, modifier: Modifier) {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(10.dp))
                .background(EmeraldCard)
                .border(1.dp, Color(0xFF21352A), RoundedCornerShape(10.dp))
                .padding(10.dp)
        ) {
            Text(title, color = TextDim, fontSize = 11.sp)
            Text(value, color = color, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        }
    }

    @Composable
    private fun OrcaField(
        value: String,
        onChange: (String) -> Unit,
        label: String,
        keyboardType: KeyboardType = KeyboardType.Text,
        modifier: Modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label, color = TextDim, fontSize = 12.sp) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Emerald,
                unfocusedBorderColor = Color(0xFF21352A),
                focusedTextColor = TextMain,
                unfocusedTextColor = TextMain,
                cursorColor = PhoenixGold
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = modifier
        )
    }

    private fun loadMessages(context: Context): List<ChatMessage> {
        val raw = context.getSharedPreferences("lababa_prefs", Context.MODE_PRIVATE)
            .getString("chat_history", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                ChatMessage(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    role = obj.optString("role", "assistant"),
                    text = obj.optString("text", ""),
                    time = obj.optString("time", ""),
                    mediaLabel = obj.optString("mediaLabel", "")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun readPendingMedia(context: Context, uri: Uri): Result<PendingMedia> = withContext(Dispatchers.IO) {
        runCatching {
            val cr = context.contentResolver
            val mime = cr.getType(uri) ?: "application/octet-stream"
            var name = "arquivo"
            cr.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) name = c.getString(idx) ?: name
            }
            if (mime.startsWith("image/")) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                var sample = 1
                while (opts.outWidth / sample > 1400 || opts.outHeight / sample > 1400) sample *= 2
                val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decOpts) }
                    ?: error("Nao consegui abrir a imagem.")
                val maxSide = maxOf(bmp.width, bmp.height).coerceAtLeast(1)
                val finalBmp = if (maxSide > 1024) {
                    val scale = 1024f / maxSide
                    Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
                } else bmp
                val baos = ByteArrayOutputStream()
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
                if (finalBmp !== bmp) finalBmp.recycle()
                bmp.recycle()
                PendingMedia(name, "image/jpeg", Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP), false)
            } else if (mime.startsWith("video/")) {
                val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: error("Nao consegui abrir o video.")
                if (bytes.size > 14 * 1024 * 1024) error("Video maior que 14 MB. Envie um video mais curto.")
                PendingMedia(name, mime, Base64.encodeToString(bytes, Base64.NO_WRAP), true)
            } else {
                error("Escolha uma foto ou um video.")
            }
        }
    }

    private fun extractLinks(text: String): List<String> {
        return Regex("https?://[^\\s\\)\\]>\"']+")
            .findAll(text)
            .map { it.value.trimEnd('.', ',', ';', '!', '?') }
            .distinct()
            .take(4)
            .toList()
    }

    private fun openExternalUrl(context: Context, url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(context, "Nao consegui abrir o link.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sharePlainText(context: Context, text: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(intent, "Enviar resposta"))
        }
    }

    private fun saveMessages(context: Context, list: List<ChatMessage>) {
        val arr = JSONArray()
        list.takeLast(80).forEach { msg ->
            arr.put(JSONObject().apply {
                put("id", msg.id)
                put("role", msg.role)
                put("text", msg.text)
                put("time", msg.time)
                put("mediaLabel", msg.mediaLabel)
            })
        }
        context.getSharedPreferences("lababa_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("chat_history", arr.toString())
            .commit()
    }

    private fun loadMemories(context: Context): List<String> {
        val raw = context.getSharedPreferences("lababa_prefs", Context.MODE_PRIVATE)
            .getString("memories", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i -> arr.getString(i) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveMemories(context: Context, list: List<String>) {
        val arr = JSONArray()
        list.takeLast(100).forEach { arr.put(it) }
        context.getSharedPreferences("lababa_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("memories", arr.toString())
            .commit()
    }

    private fun loadBizProfile(context: Context): BusinessProfile {
        val p = context.getSharedPreferences("orcafacil_prefs", Context.MODE_PRIVATE)
        return BusinessProfile(
            name = p.getString("biz_name", "") ?: "",
            phone = p.getString("biz_phone", "") ?: "",
            pixKey = p.getString("biz_pix", "") ?: "",
            validityDays = p.getString("biz_days", "7") ?: "7",
            footerNote = p.getString("biz_footer", "Garantia de 90 dias nos serviços prestados.") ?: ""
        )
    }

    private fun saveBizProfile(context: Context, profile: BusinessProfile) {
        context.getSharedPreferences("orcafacil_prefs", Context.MODE_PRIVATE).edit()
            .putString("biz_name", profile.name)
            .putString("biz_phone", profile.phone)
            .putString("biz_pix", profile.pixKey)
            .putString("biz_days", profile.validityDays)
            .putString("biz_footer", profile.footerNote)
            .apply()
    }

    private fun loadQuoteDocs(context: Context): List<QuoteDoc> {
        val raw = context.getSharedPreferences("orcafacil_prefs", Context.MODE_PRIVATE)
            .getString("docs_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val itemsArr = o.getJSONArray("items")
                val items = List(itemsArr.length()) { j ->
                    val it = itemsArr.getJSONObject(j)
                    QuoteItem(it.getString("desc"), it.getDouble("qty"), it.getDouble("price"))
                }
                QuoteDoc(
                    id = o.getString("id"),
                    number = o.getInt("number"),
                    type = o.getString("type"),
                    date = o.getString("date"),
                    clientName = o.getString("clientName"),
                    clientPhone = o.optString("clientPhone", ""),
                    items = items,
                    discount = o.optDouble("discount", 0.0),
                    notes = o.optString("notes", "")
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveQuoteDocs(context: Context, docs: List<QuoteDoc>) {
        val arr = JSONArray()
        docs.take(150).forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id)
                put("number", d.number)
                put("type", d.type)
                put("date", d.date)
                put("clientName", d.clientName)
                put("clientPhone", d.clientPhone)
                put("discount", d.discount)
                put("notes", d.notes)
                put("items", JSONArray().apply {
                    d.items.forEach { it ->
                        put(JSONObject().apply {
                            put("desc", it.description)
                            put("qty", it.qty)
                            put("price", it.unitPrice)
                        })
                    }
                })
            })
        }
        context.getSharedPreferences("orcafacil_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("docs_json", arr.toString())
            .apply()
    }

    private fun shareBackup(context: Context, messages: List<ChatMessage>, memories: List<String>) {
        val json = JSONObject().apply {
            put("app", "Alababa IA")
            put("memories", JSONArray(memories))
            put("messages", JSONArray().apply {
                messages.forEach { m ->
                    put(JSONObject().apply {
                        put("role", m.role)
                        put("text", m.text)
                        put("time", m.time)
                    })
                }
            })
        }.toString(2)

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Backup Alababa IA")
            putExtra(Intent.EXTRA_TEXT, json)
        }
        context.startActivity(Intent.createChooser(intent, "Salvar backup do Alababa IA"))
    }
}
