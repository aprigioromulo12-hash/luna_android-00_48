package com.faixa.luna0048

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class BrainPreset(
    val id: String,
    val name: String,
    val fileName: String,
    val sizeLabel: String,
    val desc: String,
    val url: String
)

object LunaEngine {

    val presets = listOf(
        BrainPreset(
            id = "gemma3_1b",
            name = "Gemma 3 1B (Recomendado)",
            fileName = "gemma-3-1b-it-Q4_K_M.gguf",
            sizeLabel = "~760 MB",
            desc = "Português muito melhor e respostas completas. Ideal para 4 GB+ de RAM.",
            url = "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf"
        ),
        BrainPreset(
            id = "qwen25_05b",
            name = "Qwen 2.5 0.5B (Leve)",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            sizeLabel = "~400 MB",
            desc = "Mais leve para aparelhos simples, mas sabe menos detalhes.",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
        )
    )

    private val mutex = Mutex()
    private var loadedFileName: String? = null
    private var completeRunner: (suspend (prompt: String, systemPrompt: String, maxTokens: Int) -> String)? = null
    private var releaseRunner: (suspend () -> Unit)? = null

    fun modelsDir(context: Context): File {
        val dir = File(context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun isModelLoaded(): Boolean = completeRunner != null

    fun currentModelName(): String? = loadedFileName

    fun localModels(context: Context): List<File> {
        return modelsDir(context)
            .listFiles { f -> f.isFile && f.name.endsWith(".gguf", ignoreCase = true) && f.length() > 10_000_000L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    suspend fun loadModel(file: File): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                if (!file.exists() || file.length() < 10_000_000L) {
                    return@withLock Result.failure(IllegalStateException("Arquivo GGUF inválido ou incompleto."))
                }
                if (loadedFileName == file.name && completeRunner != null) {
                    return@withLock Result.success(file.name)
                }
                try {
                    releaseRunner?.invoke()
                } catch (_: Exception) {
                }
                completeRunner = null
                releaseRunner = null
                loadedFileName = null

                val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
                val model = Llama.loadModel(
                    modelPath = file.absolutePath,
                    config = LlamaConfig(contextSize = 512, threads = threads)
                )
                completeRunner = { prompt, systemPrompt, maxTokens ->
                    Llama.complete(
                        model = model,
                        prompt = prompt,
                        systemPrompt = systemPrompt,
                        maxTokens = maxTokens
                    ).text
                }
                releaseRunner = {
                    Llama.releaseModel(model)
                }
                loadedFileName = file.name
                Result.success(file.name)
            } catch (t: Throwable) {
                completeRunner = null
                releaseRunner = null
                loadedFileName = null
                Result.failure(t)
            }
        }
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                releaseRunner?.invoke()
            } catch (_: Exception) {
            }
            completeRunner = null
            releaseRunner = null
            loadedFileName = null
        }
    }

    suspend fun generateReply(
        userMessage: String,
        mode: String,
        recentHistory: List<Pair<String, String>>,
        memories: List<String>
    ): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val runner = completeRunner
                ?: return@withLock Result.failure(IllegalStateException("Nenhum cérebro carregado. Toque em 🤖 e carregue o Gemma 3 1B."))

            try {
                val modeGuide = when (mode) {
                    "Biblioteca" -> "Explique de forma clara, educativa e completa."
                    "Bússola" -> "Dê direção prática em até 3 passos curtos."
                    "Olho Crítico" -> "Aponte riscos reais e o que conferir antes de agir."
                    "Projetos" -> "Organize a ideia em etapas simples e objetivas."
                    else -> "Responda de forma natural, próxima, calma e objetiva."
                }

                val memHint = if (memories.isNotEmpty()) {
                    " Fatos guardados: " + memories.takeLast(3).joinToString("; ") + "."
                } else ""

                val systemPrompt =
                    "Você é Alababa IA (Luna e Noct), IA da família do Faixa, cria do Rio de Janeiro. " +
                        "Fale em português do Brasil leve, próximo e honesto, sem forçar gíria e sem usar asteriscos. " +
                        modeGuide + memHint

                val historyBlock = recentHistory.takeLast(4).joinToString("\n") { (role, text) ->
                    val who = if (role == "user") "Faixa" else "Alababa"
                    "$who: ${text.take(180)}"
                }

                val fullPrompt = if (historyBlock.isNotBlank()) {
                    "$historyBlock\nFaixa: $userMessage\nAlababa:"
                } else {
                    userMessage
                }

                val maxTokens = if (mode == "Conversa") 96 else 128
                val raw = runner(fullPrompt, systemPrompt, maxTokens)
                val cleaned = cleanText(raw)
                if (cleaned.isBlank()) {
                    Result.failure(IllegalStateException("Resposta vazia. Tente perguntar de outro jeito."))
                } else {
                    Result.success(cleaned)
                }
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    fun cleanText(raw: String): String {
        return raw
            .replace("<end_of_turn>", "")
            .replace("<start_of_turn>", "")
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .replace("</s>", "")
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .replace(Regex("(?m)^(Alababa|Lababà):\\s*"), "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    suspend fun downloadModel(
        context: Context,
        preset: BrainPreset,
        onProgress: (Float, String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val target = File(modelsDir(context), preset.fileName)
        val tmp = File(modelsDir(context), "${preset.fileName}.part")
        var conn: HttpURLConnection? = null
        try {
            if (tmp.exists()) tmp.delete()
            var currentUrl = preset.url
            var redirects = 0
            while (redirects < 6) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "AlababaAndroid/1.0")
                }
                val code = conn.responseCode
                if (code in 301..308) {
                    val next = conn.getHeaderField("Location") ?: break
                    conn.disconnect()
                    currentUrl = next
                    redirects++
                } else {
                    break
                }
            }
            val activeConn = conn ?: return@withContext Result.failure(IllegalStateException("Falha ao conectar."))
            if (activeConn.responseCode !in 200..299) {
                return@withContext Result.failure(IllegalStateException("Erro HTTP ${activeConn.responseCode} ao baixar."))
            }
            val total = activeConn.contentLengthLong
            var downloaded = 0L
            val buffer = ByteArray(64 * 1024)
            activeConn.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                        val mb = downloaded / (1024 * 1024)
                        val totalMb = if (total > 0L) total / (1024 * 1024) else 0L
                        val label = if (totalMb > 0L) "$mb MB / $totalMb MB" else "$mb MB baixados"
                        onProgress(pct, label)
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            Result.success(target)
        } catch (t: Throwable) {
            if (tmp.exists()) tmp.delete()
            Result.failure(t)
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun importLocalGguf(context: Context, uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        try {
            var name = "modelo_importado.gguf"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    name = cursor.getString(idx) ?: name
                }
            }
            if (!name.endsWith(".gguf", ignoreCase = true)) {
                name = "$name.gguf"
            }
            val dest = File(modelsDir(context), name)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: return@withContext Result.failure(IllegalStateException("Não foi possível ler o arquivo."))
            Result.success(dest)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
