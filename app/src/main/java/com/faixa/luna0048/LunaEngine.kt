package com.faixa.luna0048

import android.content.Context
import com.llamatik.core.platform.GenStream
import com.llamatik.core.platform.LlamaBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class EngineType(val label: String) {
    MOTOR_INTERNO("Motor Interno (App Puro)"),
    OLLAMA_REDE("Rede / Wi-Fi (Ollama)")
}

enum class VoicePersona(val label: String) {
    DUO("🐦‍🔥 Luna + Noct"),
    LUNA("🌙 Só Luna"),
    NOCT("🕶 Só Noct")
}

data class BrainModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val fileName: String,
    val downloadUrl: String,
    val isGemma: Boolean
)

val AVAILABLE_BRAINS = listOf(
    BrainModel(
        id = "gemma3_1b",
        title = "Gemma 3 1B (Recomendado)",
        subtitle = "~760 MB disco • ~1,1 GB RAM • Português limpo",
        fileName = "gemma-3-1b-it-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
        isGemma = true
    ),
    BrainModel(
        id = "qwen25_05b",
        title = "Qwen 2.5 0.5B (Leve p/ Família)",
        subtitle = "~400 MB disco • ~600 MB RAM • Celulares simples",
        fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
        isGemma = false
    )
)

data class ChatMsg(
    val id: Long = System.currentTimeMillis(),
    val role: String,
    val text: String,
    val pinned: Boolean = false
)

enum class LunaMode(val label: String, val hint: String) {
    CONVERSA("Conversa", "Companheira de casa, calma, honesta e prática."),
    BUSSOLA("Bússola", "Organize opções, riscos e dê uma direção clara."),
    OLHO_CRITICO("Olho Crítico", "Aponte pontos cegos e verdades sem floreio."),
    PROJETOS("Projetos", "Quebre em passos curtos executáveis no celular."),
    TERMUX("Termux/Dev", "Comandos curtos, diretos e código limpo.")
}

object LunaEngine {

    @Volatile
    var loadedModelPath: String? = null
        private set

    fun modelsDir(context: Context): File =
        File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

    fun brainFile(context: Context, brain: BrainModel): File =
        File(modelsDir(context), brain.fileName)

    fun isBrainDownloaded(context: Context, brain: BrainModel): Boolean {
        val f = brainFile(context, brain)
        return f.exists() && f.length() > 50_000_000L
    }

    fun deleteBrain(context: Context, brain: BrainModel) {
        val f = brainFile(context, brain)
        if (loadedModelPath == f.absolutePath) {
            unloadModel()
        }
        if (f.exists()) f.delete()
        val part = File(modelsDir(context), "${brain.fileName}.part")
        if (part.exists()) part.delete()
    }

    fun unloadModel() {
        if (loadedModelPath != null) {
            runCatching { LlamaBridge.shutdown() }
            loadedModelPath = null
        }
    }

    fun cancelGeneration() {
        runCatching { LlamaBridge.nativeCancelGenerate() }
    }

    suspend fun downloadBrain(
        context: Context,
        brain: BrainModel,
        isCancelled: () -> Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val dir = modelsDir(context)
        val finalFile = File(dir, brain.fileName)
        val partFile = File(dir, "${brain.fileName}.part")
        if (partFile.exists()) partFile.delete()

        var currentUrl = brain.downloadUrl
        var conn: HttpURLConnection? = null
        var hops = 0

        try {
            while (hops < 8) {
                val url = URL(currentUrl)
                val c = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20000
                    readTimeout = 60000
                    setRequestProperty("User-Agent", "LababaFenix/1.0")
                }
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location") ?: error("Redirecionamento sem destino")
                    c.disconnect()
                    currentUrl = URL(url, loc).toString()
                    hops++
                } else {
                    conn = c
                    break
                }
            }

            val activeConn = conn ?: error("Muitos redirecionamentos no download")
            if (activeConn.responseCode !in 200..299) {
                error("Erro HTTP ${activeConn.responseCode} ao baixar modelo")
            }

            val total = activeConn.contentLengthLong
            var downloaded = 0L

            BufferedInputStream(activeConn.inputStream, 65536).use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        if (isCancelled()) {
                            partFile.delete()
                            return@withContext false
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                    output.flush()
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            true
        } catch (e: Exception) {
            if (partFile.exists()) partFile.delete()
            throw e
        } finally {
            conn?.disconnect()
        }
    }

    private fun buildSystemPrompt(
        mode: LunaMode,
        persona: VoicePersona,
        pinnedMemories: List<String>
    ): String {
        val memBlock = if (pinnedMemories.isEmpty()) {
            ""
        } else {
            "\nFatos importantes lembrados pelo usuário:\n" +
                pinnedMemories.takeLast(8).joinToString("\n") { "- $it" }
        }
        val personaHint = when (persona) {
            VoicePersona.DUO -> "Você é Lababà (Fênix: união de Luna e Noct), criada por Beto e Faixa para a família."
            VoicePersona.LUNA -> "Você é Luna do sistema Lababà, criada por Beto e Faixa, acolhedora e clara."
            VoicePersona.NOCT -> "Você é Noct do sistema Lababà, criado por Beto e Faixa, calmo, firme e direto."
        }
        return """
            $personaHint
            Responda sempre em português brasileiro claro, humano, calmo, honesto e direto.
            Se não tiver certeza de algo, diga que não sabe com sinceridade.
            Modo atual (${mode.label}): ${mode.hint}$memBlock
        """.trimIndent()
    }

    private fun formatNativePrompt(
        brain: BrainModel,
        mode: LunaMode,
        persona: VoicePersona,
        pinnedMemories: List<String>,
        history: List<ChatMsg>,
        userMsg: String
    ): String {
        val sys = buildSystemPrompt(mode, persona, pinnedMemories)
        val recent = history.takeLast(4)
        val sb = StringBuilder()

        if (brain.isGemma) {
            sb.append("<start_of_turn>user\n")
            sb.append("[INSTRUÇÕES]\n").append(sys).append("\n\n")
            if (recent.isNotEmpty()) {
                sb.append("[HISTÓRICO RECENTE]\n")
                for (m in recent) {
                    val who = if (m.role == "user") "Faixa" else "Lababà"
                    sb.append(who).append(": ").append(m.text.take(350)).append("\n")
                }
                sb.append("\n")
            }
            sb.append("[MENSAGEM ATUAL]\n").append(userMsg).append("<end_of_turn>\n")
            sb.append("<start_of_turn>model\n")
        } else {
            sb.append("<|im_start|>system\n").append(sys).append("<|im_end|>\n")
            for (m in recent) {
                val r = if (m.role == "user") "user" else "assistant"
                sb.append("<|im_start|>").append(r).append("\n").append(m.text.take(350)).append("<|im_end|>\n")
            }
            sb.append("<|im_start|>user\n").append(userMsg).append("<|im_end|>\n")
            sb.append("<|im_start|>assistant\n")
        }
        return sb.toString()
    }

    private fun cleanGeneratedText(raw: String): String {
        return raw
            .replace("<end_of_turn>", "")
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .trim()
    }

    suspend fun streamInternalReply(
        context: Context,
        brain: BrainModel,
        threads: Int,
        mode: LunaMode,
        persona: VoicePersona,
        pinnedMemories: List<String>,
        history: List<ChatMsg>,
        userMsg: String,
        onDeltaText: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val file = brainFile(context, brain)
        if (!isBrainDownloaded(context, brain)) {
            error("Cérebro '${brain.title}' ainda não foi baixado. Toque no ícone 🤖 acima para baixar.")
        }

        if (loadedModelPath != file.absolutePath) {
            unloadModel()
            LlamaBridge.updateGenerateParams(
                temperature = 0.55f,
                maxTokens = 180,
                topP = 0.90f,
                topK = 40,
                repeatPenalty = 1.15f,
                contextLength = 768,
                numThreads = threads.coerceIn(2, 6),
                useMmap = true,
                flashAttention = false,
                gpuLayers = 0
            )
            val ok = LlamaBridge.initGenerateModel(file.absolutePath)
            if (!ok) error("Não foi possível carregar o modelo na memória RAM. Tente o Qwen 0.5B mais leve.")
            loadedModelPath = file.absolutePath
        } else {
            LlamaBridge.updateGenerateParams(
                temperature = 0.55f,
                maxTokens = 180,
                topP = 0.90f,
                topK = 40,
                repeatPenalty = 1.15f
            )
        }

        val prompt = formatNativePrompt(brain, mode, persona, pinnedMemories, history, userMsg)

        suspendCancellableCoroutine { cont ->
            val acc = StringBuilder()
            var finished = false
            val stopMarkers = listOf("<end_of_turn>", "<|im_end|>", "<|endoftext|>")

            cont.invokeOnCancellation {
                cancelGeneration()
            }

            LlamaBridge.generateStream(
                prompt = prompt,
                callback = object : GenStream {
                    override fun onDelta(text: String) {
                        if (finished) return
                        acc.append(text)
                        val raw = acc.toString()
                        val hitStop = stopMarkers.any { raw.contains(it) }
                        onDeltaText(cleanGeneratedText(raw))
                        if (hitStop) {
                            cancelGeneration()
                        }
                    }

                    override fun onComplete() {
                        if (finished) return
                        finished = true
                        val finalOut = cleanGeneratedText(acc.toString())
                        if (cont.isActive) {
                            cont.resume(finalOut.ifBlank { "Pronto — pode me mandar a próxima mensagem." })
                        }
                    }

                    override fun onError(message: String) {
                        if (finished) return
                        finished = true
                        val partial = cleanGeneratedText(acc.toString())
                        if (partial.isNotBlank()) {
                            if (cont.isActive) cont.resume(partial)
                        } else if (cont.isActive) {
                            cont.resumeWithException(RuntimeException(message.ifBlank { "Erro no motor local" }))
                        }
                    }
                }
            )
        }
    }

    suspend fun askOllamaNetwork(
        baseUrl: String,
        model: String,
        mode: LunaMode,
        persona: VoicePersona,
        pinnedMemories: List<String>,
        history: List<ChatMsg>,
        userMsg: String
    ): String = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val url = URL("$cleanBase/api/chat")

        val messagesJson = JSONArray()
        messagesJson.put(JSONObject().apply {
            put("role", "system")
            put("content", buildSystemPrompt(mode, persona, pinnedMemories))
        })
        history.takeLast(4).forEach { msg ->
            messagesJson.put(JSONObject().apply {
                put("role", if (msg.role == "user") "user" else "assistant")
                put("content", msg.text.take(450))
            })
        }
        messagesJson.put(JSONObject().apply {
            put("role", "user")
            put("content", userMsg)
        })

        val payload = JSONObject().apply {
            put("model", model.trim().ifEmpty { "gemma3:1b" })
            put("messages", messagesJson)
            put("stream", false)
            put("keep_alive", "10m")
            put("options", JSONObject().apply {
                put("temperature", 0.55)
                put("num_ctx", 768)
                put("num_predict", 160)
            })
        }

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 90000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()

        if (code !in 200..299) error("Erro Ollama ($code): ${body.take(180)}")

        val json = JSONObject(body)
        json.optJSONObject("message")?.optString("content")?.trim()
            ?: error("Resposta vazia do servidor Ollama.")
    }
}
