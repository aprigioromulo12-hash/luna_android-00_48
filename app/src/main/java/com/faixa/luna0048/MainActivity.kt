package com.faixa.luna0048

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LunaApp()
        }
    }
}

private val BgDark = Color(0xFF0A0912)
private val CardDark = Color(0xFF141221)
private val LunaPink = Color(0xFFF472B6)
private val LunaGreen = Color(0xFF34D399)
private val BorderSoft = Color(0xFF2D2644)
private val TextLight = Color(0xFFF3F0FA)
private val TextDim = Color(0xFFA69EC2)

@Composable
fun LunaApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var config by remember { mutableStateOf(LunaStorage.loadConfig(context)) }
    var facts by remember { mutableStateOf(LunaStorage.loadFacts(context)) }
    var messages by remember {
        mutableStateOf(
            LunaStorage.loadChat(context).ifEmpty {
                listOf(
                    ChatEntry(
                        id = "boot-luna",
                        isUser = false,
                        text = "Oi, meu bem! Eu sou a Luna 00_48 rodando direto com você no Android 15.\nEscolha um modo ali em cima (Conversa, Bússola, Olho Crítico, Projetos ou Termux) e me conta o que tá precisando agora.\nAção: Toque no status lá no topo para conferir se o qwen2.5:0.5b já tá online no Termux.",
                        time = LunaStorage.nowTime(),
                        modeLabel = "COMPANHIA"
                    )
                )
            }
        )
    }

    var input by remember { mutableStateOf("") }
    var selectedMode by remember { mutableStateOf(LunaMode.CONVERSA) }
    var isThinking by remember { mutableStateOf(false) }
    var ollamaOnline by remember { mutableStateOf(false) }
    var availableModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var showFactsDialog by remember { mutableStateOf(false) }
    var showConfigDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    var ttsReady by remember { mutableStateOf(false) }
    var ttsInstance by remember { mutableStateOf<TextToSpeech?>(null) }

    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                engine?.language = Locale("pt", "BR")
                engine?.setPitch(1.12f)
                engine?.setSpeechRate(0.96f)
                ttsReady = true
            }
        }
        ttsInstance = engine
        onDispose {
            engine?.stop()
            engine?.shutdown()
        }
    }

    fun speakText(raw: String) {
        if (!ttsReady) return
        val clean = raw
            .replace(Regex("[*`#]"), "")
            .replace("\n", ". ")
            .take(900)
        ttsInstance?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "luna_${System.currentTimeMillis()}")
    }

    fun refreshOllamaStatus() {
        scope.launch {
            val (ok, models) = withContext(Dispatchers.IO) {
                OllamaClient.checkStatus(config.ollamaUrl)
            }
            ollamaOnline = ok
            availableModels = models
        }
    }

    LaunchedEffect(config.ollamaUrl) {
        refreshOllamaStatus()
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                input = if (input.isBlank()) spoken else "$input $spoken"
            }
        }
    }

    fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale com a Luna...")
        }
        try {
            micLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Ditado de voz não disponível neste aparelho.", Toast.LENGTH_SHORT).show()
        }
    }

    fun sendMessage(customText: String? = null) {
        val text = (customText ?: input).trim()
        if (text.isBlank() || isThinking) return

        val userEntry = ChatEntry(
            id = "u-${System.currentTimeMillis()}",
            isUser = true,
            text = text,
            time = LunaStorage.nowTime(),
            modeLabel = selectedMode.label
        )
        val afterUser = messages + userEntry
        messages = afterUser
        LunaStorage.saveChat(context, afterUser)
        if (customText == null) input = ""
        isThinking = true

        scope.launch {
            val (answer, isFallback) = withContext(Dispatchers.IO) {
                OllamaClient.askLuna(
                    config = config,
                    mode = selectedMode,
                    facts = facts,
                    recentHistory = afterUser.dropLast(1),
                    userMessage = text
                )
            }
            ollamaOnline = !isFallback
            val botEntry = ChatEntry(
                id = "l-${System.currentTimeMillis()}",
                isUser = false,
                text = answer,
                time = LunaStorage.nowTime(),
                modeLabel = selectedMode.badge,
                offlineFallback = isFallback
            )
            val afterBot = afterUser + botEntry
            messages = afterBot
            LunaStorage.saveChat(context, afterBot)
            isThinking = false
            if (config.voiceEnabled) {
                speakText(answer)
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .systemBarsPadding()
            .imePadding(),
        color = BgDark
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardDark)
                    .border(1.dp, BorderSoft)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "🌙 LUNA 00_48",
                            color = LunaPink,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            text = "${config.modelName} • ${if (ollamaOnline) "TERMUX ONLINE" else "TOQUE P/ CONECTAR"}",
                            color = if (ollamaOnline) LunaGreen else Color(0xFFFBBF24),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.clickable { refreshOllamaStatus() }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HudChip("🧠 ${facts.size}") { showFactsDialog = true }
                        HudChip(if (config.voiceEnabled) "🔊" else "🔇") {
                            val updated = config.copy(voiceEnabled = !config.voiceEnabled)
                            config = updated
                            LunaStorage.saveConfig(context, updated)
                            if (!updated.voiceEnabled) ttsInstance?.stop()
                        }
                        HudChip("⚙") { showConfigDialog = true }
                        HudChip("🗑") { showClearConfirm = true }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LunaMode.entries.forEach { mode ->
                        val active = mode == selectedMode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (active) LunaPink.copy(alpha = 0.22f) else BgDark)
                                .border(
                                    1.dp,
                                    if (active) LunaPink else BorderSoft,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { selectedMode = mode }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = mode.label,
                                color = if (active) Color.White else TextDim,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatBubble(
                        entry = msg,
                        onSpeak = { speakText(msg.text) },
                        onStopSpeak = { ttsInstance?.stop() },
                        onSaveFact = {
                            val factText = msg.text.take(180).replace("\n", " ")
                            val next = (facts + factText).distinct().takeLast(50)
                            facts = next
                            LunaStorage.saveFacts(context, next)
                            Toast.makeText(context, "Guardado na memória fixa!", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                if (isThinking) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CardDark)
                                .border(1.dp, LunaPink.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "🌙 Luna (${config.modelName}) tá pensando com calma...",
                                color = LunaPink,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CardDark)
                    .border(1.dp, BorderSoft)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HudChip("🎙") { startVoiceInput() }
                Spacer(modifier = Modifier.width(6.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            "Fale com a Luna (${selectedMode.label})...",
                            color = TextDim,
                            fontSize = 12.sp
                        )
                    },
                    maxLines = 3,
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { sendMessage() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LunaPink,
                        unfocusedBorderColor = BorderSoft,
                        focusedTextColor = TextLight,
                        unfocusedTextColor = TextLight,
                        cursorColor = LunaPink
                    )
                )
                Spacer(modifier = Modifier.width(6.dp))
                Button(
                    onClick = { sendMessage() },
                    enabled = !isThinking && input.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = LunaPink)
                ) {
                    Text("IR", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showFactsDialog) {
        FactsDialog(
            facts = facts,
            onAddFact = { newFact ->
                val next = (facts + newFact.trim()).distinct().takeLast(50)
                facts = next
                LunaStorage.saveFacts(context, next)
            },
            onDeleteFact = { idx ->
                val next = facts.filterIndexed { i, _ -> i != idx }
                facts = next
                LunaStorage.saveFacts(context, next)
            },
            onExport = {
                val backup = LunaStorage.exportBackupJson(context)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Backup Luna 00_48")
                    putExtra(Intent.EXTRA_TEXT, backup)
                }
                context.startActivity(Intent.createChooser(share, "Exportar memória da Luna"))
            },
            onDismiss = { showFactsDialog = false }
        )
    }

    if (showConfigDialog) {
        ConfigDialog(
            config = config,
            ollamaOnline = ollamaOnline,
            availableModels = availableModels,
            onSave = { updated ->
                config = updated
                LunaStorage.saveConfig(context, updated)
                refreshOllamaStatus()
                showConfigDialog = false
            },
            onDismiss = { showConfigDialog = false }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = CardDark,
            title = { Text("Limpar conversa?", color = LunaPink) },
            text = {
                Text(
                    "Isso limpa apenas as mensagens da tela. Seus Fatos Fixos na memória continuam salvos.",
                    color = TextLight,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        messages = emptyList()
                        LunaStorage.saveChat(context, emptyList())
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE11D48))
                ) { Text("Limpar") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancelar", color = TextDim)
                }
            }
        )
    }
}

@Composable
fun HudChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(BgDark)
            .border(1.dp, BorderSoft, RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = TextLight,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
fun ChatBubble(
    entry: ChatEntry,
    onSpeak: () -> Unit,
    onStopSpeak: () -> Unit,
    onSaveFact: () -> Unit
) {
    val bg = if (entry.isUser) Color(0xFF14241D) else CardDark
    val border = if (entry.isUser) LunaGreen.copy(alpha = 0.6f) else LunaPink.copy(alpha = 0.6f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .padding(11.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (entry.isUser) "FAIXA • ${entry.time}" else "🌙 LUNA (${entry.modeLabel}) • ${entry.time}",
                color = if (entry.isUser) LunaGreen else LunaPink,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!entry.isUser) {
                    Text(
                        text = "🔊",
                        fontSize = 13.sp,
                        modifier = Modifier.clickable { onSpeak() }
                    )
                    Text(
                        text = "⏹",
                        fontSize = 13.sp,
                        modifier = Modifier.clickable { onStopSpeak() }
                    )
                }
                Text(
                    text = "📌",
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onSaveFact() }
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = entry.text,
            color = TextLight,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
    }
}

@Composable
fun FactsDialog(
    facts: List<String>,
    onAddFact: (String) -> Unit,
    onDeleteFact: (Int) -> Unit,
    onExport: () -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardDark,
        title = { Text("Memória Fixa da Luna", color = LunaPink, fontSize = 16.sp) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Salve metas, valores e fatos importantes para a Luna nunca esquecer.",
                    color = TextDim,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Ex: Meu foco é sair das dívidas com meu projeto...", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextLight,
                        unfocusedTextColor = TextLight,
                        focusedBorderColor = LunaPink,
                        unfocusedBorderColor = BorderSoft
                    )
                )
                Button(
                    onClick = {
                        if (draft.isNotBlank()) {
                            onAddFact(draft)
                            draft = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LunaGreen),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Salvar na Memória Fixa", color = Color.Black, fontWeight = FontWeight.Bold) }

                facts.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(BgDark, RoundedCornerShape(6.dp))
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item, color = TextLight, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(
                            "✕",
                            color = Color(0xFFF43F5E),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable { onDeleteFact(idx) }
                                .padding(start = 8.dp)
                        )
                    }
                }
                OutlinedButton(onClick = onExport, modifier = Modifier.fillMaxWidth()) {
                    Text("Exportar Backup JSON", color = LunaPink)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Fechar", color = LunaPink) }
        }
    )
}

@Composable
fun ConfigDialog(
    config: LunaConfig,
    ollamaOnline: Boolean,
    availableModels: List<String>,
    onSave: (LunaConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var urlInput by remember { mutableStateOf(config.ollamaUrl) }
    var modelInput by remember { mutableStateOf(config.modelName) }
    var voiceInput by remember { mutableStateOf(config.voiceEnabled) }

    val termuxCmd = "termux-wake-lock && OLLAMA_ORIGINS=\"*\" ollama serve"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardDark,
        title = { Text("Conexão Termux + Ollama", color = LunaPink, fontSize = 16.sp) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (ollamaOnline) "Status: ONLINE (${availableModels.joinToString()})"
                    else "Status: OFFLINE — inicie o servidor no Termux abaixo:",
                    color = if (ollamaOnline) LunaGreen else Color(0xFFFBBF24),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BgDark, RoundedCornerShape(6.dp))
                        .border(1.dp, BorderSoft, RoundedCornerShape(6.dp))
                        .clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Termux", termuxCmd))
                            Toast.makeText(context, "Comando copiado!", Toast.LENGTH_SHORT).show()
                        }
                        .padding(8.dp)
                ) {
                    Text(
                        "$termuxCmd\n(toque para copiar)",
                        color = LunaGreen,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("URL Ollama", fontSize = 11.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextLight,
                        unfocusedTextColor = TextLight
                    )
                )
                OutlinedTextField(
                    value = modelInput,
                    onValueChange = { modelInput = it },
                    label = { Text("Modelo", fontSize = 11.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextLight,
                        unfocusedTextColor = TextLight
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Voz automática (pt-BR)", color = TextLight, fontSize = 13.sp)
                    Switch(checked = voiceInput, onCheckedChange = { voiceInput = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(LunaConfig(urlInput, modelInput, voiceInput)) },
                colors = ButtonDefaults.buttonColors(containerColor = LunaPink)
            ) { Text("Salvar", color = Color.Black, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Fechar", color = TextDim) }
        }
    )
}
