package com.faixa.luna0048

import android.content.Context
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import kotlinx.coroutines.Dispatchers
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
    val downloadUrl: String
)

val AVAILABLE_BRAINS = listOf(
    BrainModel(
        id = "gemma3_1b",
        title = "Gemma 3 1B (Recomendado)",
        subtitle = "~760 MB disco • ~1,1 GB RAM • Português limpo",
        fileName = "gemma-3-1b-it-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf"
    ),
    BrainModel(
        id = "qwen25_05b",
        title = "Qwen 2.5 0.5B (Leve p/ Família)",
        subtitle = "~400 MB disco • ~600 MB RAM • Celulares simples",
        fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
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

    private var completeRunner: (suspend (prompt: String, systemPrompt: String, maxTokens: Int) -> String)? = null
    private var releaseRunner: (suspend () -> Unit)? = null

    fun modelsDir(context: Context): File =
        File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

    fun brainFile(context: Context, brain: BrainModel): File =
        File(modelsDir(context), brain.fileName)

    fun isBrainDownloaded(context: Context, brain: BrainModel): Boolean {
        val f = brainFile(context, brain)
        return f.exists() && f.length() > 50_000_000L
    }

    suspend fun deleteBrain(context: Context, brain: BrainModel) = withContext(Dispatchers.IO) {
        val f = brainFile(context, brain)
        if (loadedModelPath == f.absolutePath) {
            unloadModel()
        }
        if (f.exists()) f.delete()
        val part = File(modelsDir(context), "${brain.fileName}.part")
        if (part.exists()) part.delete()
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        val releaser = releaseRunner
        releaseRunner = null
        completeRunner = null
        loadedModelPath = null
        if (releaser != null) {
            runCatching { releaser() }
        }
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

    private fun buildUserPrompt(history: List<ChatMsg>, userMsg: String): String {
        val recent = history.takeLast(4)
        if (recent.isEmpty()) return userMsg
        val histText = recent.joinToString("\n") { m ->
            val who = if (m.role == "user") "Faixa" else "Lababà"
            "$who: ${m.text.take(300)}"
        }
        return "Contexto recente da conversa:\n$histText\n\nMensagem atual:\n$userMsg"
    }

    suspend fun askInternalReply(
        context: Context,
        brain: BrainModel,
        threads: Int,
        mode: LunaMode,
        persona: VoicePersona,
        pinnedMemories: List<String>,
        history: List<ChatMsg>,
        userMsg: String
    ): String = withContext(Dispatchers.IO) {
        val file = brainFile(context, brain)
        if (!isBrainDownloaded(context, brain)) {
            error("Cérebro '${brain.title}' ainda não foi baixado. Toque no ícone 🤖 acima para baixar.")
        }

        if (loadedModelPath != file.absolutePath || completeRunner == null) {
            unloadModel()
            val model = Llama.loadModel(
                modelPath = file.absolutePath,
                config = LlamaConfig(
                    contextSize = 768,
                    threads = threads.coerceIn(2, 6)
                )
            )
            completeRunner = { prompt, sys, maxTok ->
                Llama.complete(
                    model,
                    prompt = prompt,
                    systemPrompt = sys,
                    maxTokens = maxTok
                ).text
            }
            releaseRunner = {
                Llama.releaseModel(model)
            }
            loadedModelPath = file.absolutePath
        }

        val runner = completeRunner ?: error("Motor não inicializado.")
        val sys = buildSystemPrompt(mode, persona, pinnedMemories)
        val fullUserPrompt = buildUserPrompt(history, userMsg)
        val raw = runner(fullUserPrompt, sys, 180)
        raw
            .replace("<end_of_turn>", "")
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .trim()
            .ifBlank { "Pronto — pode mandar a próxima mensagem." }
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
