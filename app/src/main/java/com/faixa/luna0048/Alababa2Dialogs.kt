package com.faixa.luna0048

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch

private val DlgSurface = Color(0xFF141821)
private val DlgCard = Color(0xFF1B2230)
private val DlgOrange = Color(0xFFFF7A33)
private val DlgGold = Color(0xFFFFD166)
private val DlgEmerald = Color(0xFF2EE6A6)
private val DlgRose = Color(0xFFFF4D8D)
private val DlgText = Color(0xFFF3F6FA)
private val DlgDim = Color(0xFF94A3B8)

@Composable
fun HybridEnginePanel(
    config: BrainConfig,
    onConfigChanged: (BrainConfig) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenGuide: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mode by remember(config) { mutableStateOf(config.mode) }
    var geminiKey by remember(config) { mutableStateOf(config.geminiKey) }
    var geminiModel by remember(config) { mutableStateOf(config.geminiModel) }
    var ollamaUrl by remember(config) { mutableStateOf(config.ollamaUrl) }
    var ollamaModel by remember(config) { mutableStateOf(config.ollamaModel) }
    var showKey by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    var availableGeminiModels by remember { mutableStateOf<List<String>>(emptyList()) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "❤️ Trindade IA 3.4.1 — Familia",
            color = DlgGold,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onOpenLibrary,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = DlgCard, contentColor = DlgGold),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("📚 Dicas Prontas", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onOpenGuide,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = DlgCard, contentColor = DlgEmerald),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("❓ Como Usar", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        Surface(
            color = DlgCard,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DlgEmerald)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Ligar em 3 passos (1 vez so):",
                    color = DlgEmerald,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )

                Button(
                    onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))
                            context.startActivity(intent)
                        }.onFailure {
                            Toast.makeText(context, "Abra no navegador: aistudio.google.com/apikey", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1F3B36), contentColor = DlgEmerald),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("1️⃣ Pegar minha chave gratis (Google)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedTextField(
                    value = geminiKey,
                    onValueChange = {
                        geminiKey = it
                        availableGeminiModels = emptyList()
                    },
                    label = { Text("2️⃣ Cole a chave aqui (AIza...)", fontSize = 13.sp) },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(if (showKey) "Ocultar" else "Ver", color = DlgGold, fontSize = 12.sp)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    enabled = !testing,
                    onClick = {
                        val nextMode = if (mode == EngineMode.OFFLINE || mode == EngineMode.OLLAMA) EngineMode.AUTO else mode
                        mode = nextMode
                        val updated = BrainConfig(nextMode, geminiKey, geminiModel, ollamaUrl, ollamaModel)
                        HybridBrain.saveConfig(context, updated)
                        onConfigChanged(updated)
                        testing = true
                        statusMsg = "Ligando e testando..."
                        scope.launch {
                            val res = HybridBrain.testGemini(geminiKey, geminiModel)
                            testing = false
                            statusMsg = res.fold(
                                onSuccess = { "✅ Tudo pronto! Pode fechar e conversar." },
                                onFailure = { "❌ Confira a chave ou a internet: ${it.message}" }
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = DlgEmerald, contentColor = Color.Black),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        if (testing) "Testando..." else "3️⃣ Ligar Trindade Agora!",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

                if (statusMsg.isNotBlank()) {
                    Text(
                        statusMsg,
                        color = if (statusMsg.startsWith("✅")) DlgEmerald else DlgRose,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        OutlinedButton(
            onClick = { showAdvanced = !showAdvanced },
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, Color(0xFF334155))
        ) {
            Text(
                if (showAdvanced) "▲ Esconder Opcoes Avancadas" else "🛠️ Opcoes Avancadas (Ollama / Offline / Modelo)",
                color = DlgDim,
                fontSize = 12.sp
            )
        }

        if (showAdvanced) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EngineMode.entries.forEach { item ->
                    val selected = mode == item
                    Surface(
                        color = if (selected) DlgOrange else DlgCard,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (selected) DlgGold else Color(0xFF2D3748)),
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                mode = item
                                val updated = BrainConfig(item, geminiKey, geminiModel, ollamaUrl, ollamaModel)
                                HybridBrain.saveConfig(context, updated)
                                onConfigChanged(updated)
                            }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.shortLabel,
                                color = if (selected) Color.Black else DlgText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                enabled = !testing && geminiKey.isNotBlank(),
                onClick = {
                    testing = true
                    statusMsg = "Consultando modelos disponíveis para sua chave..."
                    scope.launch {
                        val result = HybridBrain.availableGeminiFlashModels(geminiKey)
                        testing = false
                        result.onSuccess { models ->
                            availableGeminiModels = models
                            statusMsg = "Modelos encontrados: ${models.joinToString()}"
                        }.onFailure {
                            statusMsg = "Não consegui listar os modelos: ${it.message}"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Buscar nomes atuais dos modelos Gemini", color = DlgGold, fontSize = 12.sp)
            }

            availableGeminiModels.chunked(2).forEach { rowModels ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowModels.forEach { id ->
                        val active = geminiModel == id
                        OutlinedButton(
                            onClick = {
                                geminiModel = id
                                val updated = BrainConfig(mode, geminiKey, id, ollamaUrl, ollamaModel)
                                HybridBrain.saveConfig(context, updated)
                                onConfigChanged(updated)
                            },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, if (active) DlgGold else Color(0xFF3A4458))
                        ) {
                            Text(id, color = if (active) DlgGold else DlgDim, fontSize = 11.sp)
                        }
                    }
                }
            }

            Surface(
                color = DlgCard,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Color(0xFF2D3748))
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("🦙 Ollama (Termux ou PC na rede)", color = DlgGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    OutlinedTextField(
                        value = ollamaUrl,
                        onValueChange = { ollamaUrl = it },
                        label = { Text("URL do Ollama", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ollamaModel,
                        onValueChange = { ollamaModel = it },
                        label = { Text("Modelo (ex: gemma3:1b)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        enabled = !testing,
                        onClick = {
                            val updated = BrainConfig(mode, geminiKey, geminiModel, ollamaUrl, ollamaModel)
                            HybridBrain.saveConfig(context, updated)
                            onConfigChanged(updated)
                            testing = true
                            statusMsg = "Testando Ollama..."
                            scope.launch {
                                val res = HybridBrain.testOllama(ollamaUrl, ollamaModel)
                                testing = false
                                statusMsg = res.fold(
                                    onSuccess = { "✅ Ollama conectado!" },
                                    onFailure = { "❌ ${it.message}" }
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("🔌 Testar e Salvar Ollama", color = DlgGold, fontSize = 12.sp)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF2D3748))
            )
            Text("📦 Modelos Sem Internet (abaixo):", color = DlgDim, fontSize = 12.sp)
        }
    }
}

@Composable
fun LibraryDialog(
    onDismiss: () -> Unit,
    onSendToChat: (String) -> Unit,
    onRunNow: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    var items by remember { mutableStateOf(LibraryStore.loadItems(context)) }
    var search by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newCat by remember { mutableStateOf("Familia") }
    var newContent by remember { mutableStateOf("") }

    val filtered = remember(items, search) {
        if (search.isBlank()) items
        else items.filter {
            it.title.contains(search, true) ||
                it.category.contains(search, true) ||
                it.content.contains(search, true)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = DlgSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DlgGold),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("📚 Dicas & Biblioteca", color = DlgGold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Row {
                        TextButton(onClick = { showAdd = !showAdd }) {
                            Text(if (showAdd) "Cancelar" else "+ Guardar Nova", color = DlgEmerald, fontSize = 12.sp)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("Fechar", color = DlgDim, fontSize = 12.sp)
                        }
                    }
                }

                if (showAdd) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Nome curto (ex: Receita da Vo)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newCat,
                        onValueChange = { newCat = it },
                        label = { Text("Grupo (Familia, Casa, Estudo...)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newContent,
                        onValueChange = { newContent = it },
                        label = { Text("Texto ou pedido pronto", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            if (newTitle.isNotBlank() && newContent.isNotBlank()) {
                                items = LibraryStore.addItem(context, newTitle, newCat, newContent)
                                newTitle = ""
                                newContent = ""
                                showAdd = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = DlgEmerald, contentColor = Color.Black)
                    ) {
                        Text("Salvar na Biblioteca", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Procurar assunto...", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filtered.forEach { item ->
                        Surface(
                            color = DlgCard,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFF2D3748)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(item.title, color = DlgGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(item.category, color = DlgEmerald, fontSize = 11.sp)
                                }
                                Text(item.content, color = DlgText, fontSize = 13.sp)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(onClick = { items = LibraryStore.deleteItem(context, item.id) }) {
                                        Text("Apagar", color = DlgRose, fontSize = 11.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { onSendToChat(item.content) },
                                        border = BorderStroke(1.dp, DlgGold)
                                    ) {
                                        Text("✏️ Editar", color = DlgGold, fontSize = 12.sp)
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Button(
                                        onClick = { (onRunNow ?: onSendToChat)(item.content) },
                                        colors = ButtonDefaults.buttonColors(containerColor = DlgEmerald, contentColor = Color.Black)
                                    ) {
                                        Text("🧠 Enviar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FamilyGuideDialog(
    onDismiss: () -> Unit,
    onOpenEngine: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = DlgSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DlgEmerald),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("❓ Como Usar (Bem Facil)", color = DlgEmerald, fontWeight = FontWeight.Bold, fontSize = 17.sp)

                Text(
                    "1) Como ligar pela primeira vez:\n" +
                        "• Toque no botao la em cima ('🔑 Ligar IA').\n" +
                        "• Toque em '1️⃣ Pegar minha chave gratis'.\n" +
                        "• Entre com seu Gmail, toque em 'Create API key' e copie o codigo.\n" +
                        "• Volte aqui, cole na caixa '2️⃣' e aperte o botao verde '3️⃣ Ligar Trindade Agora!'.",
                    color = DlgText,
                    fontSize = 13.sp
                )
                Text(
                    "2) Como conversar ou mandar audio:\n" +
                        "• Escreva sua pergunta embaixo ou aperte o microfone 🎙️ para falar com a voz.\n" +
                        "• Ela responde falando com voce tambem.",
                    color = DlgText,
                    fontSize = 13.sp
                )
                Text(
                    "3) Sem ideia do que perguntar?\n" +
                        "• Toque em '📚 Dicas Prontas' para usar ideias prontas para familia, paz nas conversas, estudos, receitas e trabalho.",
                    color = DlgText,
                    fontSize = 13.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Fechar", color = DlgDim)
                    }
                    Button(
                        onClick = onOpenEngine,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = DlgEmerald, contentColor = Color.Black)
                    ) {
                        Text("Ligar Chave", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
