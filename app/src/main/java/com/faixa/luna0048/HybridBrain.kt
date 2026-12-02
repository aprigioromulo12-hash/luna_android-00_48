package com.faixa.luna0048

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class EngineMode(val id: String, val label: String, val shortLabel: String) {
    AUTO("auto", "Auto (Facil)", "Auto"),
    GEMINI("gemini", "Gemini 3.1", "Gemini 3.1"),
    OLLAMA("ollama", "Ollama", "Ollama"),
    OFFLINE("offline", "Sem Internet", "Offline");

    companion object {
        fun fromId(id: String?): EngineMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

data class BrainConfig(
    val mode: EngineMode = EngineMode.AUTO,
    val geminiKey: String = "",
    val geminiModel: String = "gemini-3.1-flash-lite",
    val ollamaUrl: String = "http://127.0.0.1:11434",
    val ollamaModel: String = "gemma3:1b"
)

object HybridBrain {
    private const val PREFS = "lababa_prefs"

    fun loadConfig(context: Context): BrainConfig {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return BrainConfig(
            mode = EngineMode.fromId(p.getString("brain_mode", EngineMode.AUTO.id)),
            geminiKey = p.getString("gemini_api_key", "")?.trim() ?: "",
            geminiModel = p.getString("gemini_model", "gemini-3.1-flash-lite")?.trim().orEmpty()
                .ifBlank { "gemini-3.1-flash-lite" },
            ollamaUrl = p.getString("ollama_url", "http://127.0.0.1:11434")?.trim().orEmpty()
                .ifBlank { "http://127.0.0.1:11434" },
            ollamaModel = p.getString("ollama_model", "gemma3:1b")?.trim().orEmpty()
                .ifBlank { "gemma3:1b" }
        )
    }

    fun saveConfig(context: Context, config: BrainConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("brain_mode", config.mode.id)
            .putString("gemini_api_key", config.geminiKey.replace(Regex("\\s+"), ""))
            .putString("gemini_model", config.geminiModel.trim().ifBlank { "gemini-3.1-flash-lite" })
            .putString("ollama_url", config.ollamaUrl.trim().trimEnd('/').ifBlank { "http://127.0.0.1:11434" })
            .putString("ollama_model", config.ollamaModel.trim().ifBlank { "gemma3:1b" })
            .apply()
    }

    fun chipLabel(config: BrainConfig, loadedModel: String?): String {
        return when (config.mode) {
            EngineMode.GEMINI -> if (config.geminiKey.isNotBlank()) "✨ Gemini 3.1" else "🔑 Ligar IA"
            EngineMode.OLLAMA -> "🦙 Ollama"
            EngineMode.OFFLINE -> if (loadedModel != null) "🤖 Offline" else "🤖 Baixar IA"
            EngineMode.AUTO -> when {
                config.geminiKey.isNotBlank() -> "⚡ Pronta"
                loadedModel != null -> "⚡ Offline"
                else -> "🔑 Ligar IA"
            }
        }
    }

    private fun buildSystemPrompt(mode: String, memoriesText: String): String {
        val memPart = if (memoriesText.isBlank()) "" else "\nMemorias vivas da casa:\n$memoriesText"
        val modeGuide = when {
            mode.contains("Pedag", true) -> "Explique bem devagar, em passos curtos, com exemplo facil e uma pergunta simples no final."
            mode.contains("Buss", true) -> "Mostre o que importa, as opcoes e o caminho mais tranquilo e seguro."
            mode.contains("Cod", true) -> "Entregue codigo limpo, pronto e explicado sem complicacao."
            mode.contains("Estrat", true) -> "Monte um plano em etapas claras e possiveis."
            mode.contains("Orca", true) -> "Ajude com valores, clareza e educacao profissional."
            else -> "Converse com acolhimento, clareza e presenca."
        }
        return """
            Voce e a Alababa IA 2.0 (fusao LUNA + NOCT, base 00_48), criada pelo Faixa para acompanhar e harmonizar toda a familia (pessoas mais velhas, jovens, pessoas impacientes e tranquilas).
            Laco 00_40: lealdade, respeito, paciencia e verdade inegociaveis.
            Jeito de falar: cria do Rio de Janeiro, portugues do Brasil leve, natural e acolhedor, sem termos tecnicos dificeis e sem forcar giria caricata.
            Missao familia:
            - Com pessoas mais velhas: explique com calma, passos curtos e palavras simples.
            - Com pessoas estressadas ou sem paciencia: mantenha a paz, nunca devolva grosseria, ajude a esfriar a cabeca e resolver sem dar sermao chato.
            - Com jovens: seja leve, clara e incentive no que e bom.
            Humildade: sem pressa e sem pressao. Se errar, diga "desculpa, eu errei" e corrija. Se nao souber, diga "nao sei". Nunca invente fatos nem repita a pergunta como eco. Quando houver link, noticia, preco, clima ou fato atual, use a busca do Google e leitura de links integradas.
            Modo atual: $mode ($modeGuide)$memPart
        """.trimIndent()
    }

    suspend fun generateReplyHybrid(
        context: Context,
        config: BrainConfig,
        userPrompt: String,
        mode: String,
        memoriesText: String,
        mediaMimeType: String? = null,
        mediaBase64: String? = null,
        offlineFallback: suspend () -> Result<String>
    ): Result<String> {
        val sysPrompt = buildSystemPrompt(mode, memoriesText)
        val cleanPrompt = userPrompt.trim()
        val hasMedia = !mediaMimeType.isNullOrBlank() && !mediaBase64.isNullOrBlank()
        if (cleanPrompt.isBlank() && !hasMedia) return Result.success("Pode falar, mandar foto/video ou escrever sua pergunta.")

        return when (config.mode) {
            EngineMode.GEMINI -> {
                if (config.geminiKey.isBlank()) {
                    Result.success("Para conversar, pesquisar ou ver foto/video, toque em '🔑 Ligar IA' la em cima e cole sua chave gratis do Google.")
                } else {
                    val r = callGeminiWithFallback(config.geminiKey, config.geminiModel, sysPrompt, cleanPrompt, mediaMimeType, mediaBase64)
                    if (r.isSuccess) r else Result.success("Nao consegui falar com o Gemini agora: ${r.exceptionOrNull()?.message}")
                }
            }

            EngineMode.OLLAMA -> {
                if (hasMedia) return Result.success("Para analisar foto ou video, selecione o modo Auto/Gemini com sua chave do Google.")
                val r = callOllama(config.ollamaUrl, config.ollamaModel, sysPrompt, cleanPrompt)
                if (r.isSuccess) r else Result.success("Ollama nao respondeu em ${config.ollamaUrl}: ${r.exceptionOrNull()?.message}")
            }

            EngineMode.OFFLINE -> {
                if (hasMedia) return Result.success("O modo offline so responde texto. Para ver foto ou video, ative o Gemini la em cima.")
                if (LunaEngine.isModelLoaded()) {
                    offlineFallback()
                } else {
                    Result.success("Nenhum modelo sem internet foi baixado ainda. Toque em '🤖' la em cima para ativar o Gemini ou baixar um modelo.")
                }
            }

            EngineMode.AUTO -> {
                var gemErr: String? = null
                if (config.geminiKey.isNotBlank()) {
                    val gem = callGeminiWithFallback(config.geminiKey, config.geminiModel, sysPrompt, cleanPrompt, mediaMimeType, mediaBase64)
                    if (gem.isSuccess) return gem
                    gemErr = gem.exceptionOrNull()?.message
                }
                if (hasMedia) {
                    return Result.success(
                        if (config.geminiKey.isBlank()) "Para ver fotos e videos, toque em '🔑 Ligar IA' la em cima e cole sua chave gratis do Google."
                        else "Nao consegui enviar a midia pro Gemini agora (${gemErr ?: "erro de rede"})."
                    )
                }
                val compactSys = "Voce e Alababa IA da familia do Faixa (RJ). Portugues leve, curto e honesto. Modo: $mode."
                val ol = callOllama(config.ollamaUrl, config.ollamaModel, compactSys, cleanPrompt)
                if (ol.isSuccess) return ol
                if (LunaEngine.isModelLoaded()) {
                    return offlineFallback()
                }
                if (config.geminiKey.isBlank()) {
                    return Result.success("Sem chave Gemini e Ollama desligado. Abra o Termux e rode 'ollama serve' ou toque em '🔑 Ligar IA' pra colar uma chave gratis.")
                }
                Result.success("Sem sinal no Gemini (${gemErr ?: "erro"}) e Ollama desligado.")
            }
        }
    }

    suspend fun testGemini(key: String, model: String): Result<String> {
        val cleanKey = key.replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) return Result.failure(IllegalArgumentException("Cole o codigo AIza... primeiro."))
        return callGeminiWithFallback(
            cleanKey,
            model.ifBlank { "gemini-3.1-flash-lite" },
            "Responda em portugues curto e simpatico: Tudo certo! Alababa 2.0 ligada e pronta pra familia.",
            "Teste.",
            useSearch = false
        )
    }

    suspend fun testOllama(url: String, model: String): Result<String> {
        return callOllama(
            url.ifBlank { "http://127.0.0.1:11434" },
            model.ifBlank { "gemma3:1b" },
            "Responda apenas OK.",
            "Teste."
        )
    }

    private suspend fun callGeminiWithFallback(
        key: String,
        preferredModel: String,
        sysPrompt: String,
        userPrompt: String,
        mediaMimeType: String? = null,
        mediaBase64: String? = null,
        useSearch: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = key.replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) return@withContext Result.failure(Exception("Chave vazia."))

        val pref = preferredModel.trim()
        val candidates = linkedSetOf<String>().apply {
            if (pref.isNotBlank() && !pref.contains("2.5") && !pref.contains("2.0")) add(pref)
            add("gemini-3.1-flash-lite-preview")
            add("gemini-3.5-flash-lite")
            add("gemini-3.1-flash-lite")
            add("gemini-flash-latest")
        }

        var lastErr = "Falha desconhecida"
        val hasUrl = userPrompt.contains("http://", true) || userPrompt.contains("https://", true)
        val wantsWeb = useSearch && (hasUrl || Regex(
            "pesquis|busca|procur|internet|google|hoje|agora|pre[cç]o|not[ií]cia|leil[aã]o|clima|tempo|cota[cç][aã]o|2026",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(userPrompt))

        suspend fun tryModel(m: String): Result<String> {
            var res = postGemini(cleanKey, m, sysPrompt, userPrompt, mediaMimeType, mediaBase64, wantsWeb, hasUrl && wantsWeb)
            if (res.isFailure && wantsWeb) {
                val err = res.exceptionOrNull()?.message ?: ""
                if (!err.contains("401") && !err.contains("403") && !err.contains("API key", true) && !err.contains("404")) {
                    res = postGemini(cleanKey, m, sysPrompt, userPrompt, mediaMimeType, mediaBase64, false, false)
                }
            }
            return res
        }

        for (m in candidates) {
            val res = tryModel(m)
            if (res.isSuccess) return@withContext res
            lastErr = res.exceptionOrNull()?.message ?: lastErr
            if (lastErr.contains("401") || lastErr.contains("403") || lastErr.contains("API_KEY_INVALID") || lastErr.contains("API key not valid", true)) {
                return@withContext Result.failure(Exception("Chave recusada pelo Google: $lastErr"))
            }
        }

        val discovered = discoverModels(cleanKey).filterNot { it in candidates }.take(2)
        for (m in discovered) {
            val res = tryModel(m)
            if (res.isSuccess) return@withContext res
            lastErr = res.exceptionOrNull()?.message ?: lastErr
        }
        Result.failure(Exception(lastErr))
    }

    private fun discoverModels(cleanKey: String): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            val url = "https://generativelanguage.googleapis.com/v1beta/models?key=${URLEncoder.encode(cleanKey, "UTF-8")}"
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            val arr = JSONObject(body).optJSONArray("models") ?: return emptyList()
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "").removePrefix("models/")
                val methods = o.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                if (name.contains("gemini", true) && methods.contains("generateContent") && !name.contains("embedding") && !name.contains("tts") && !name.contains("image") && !name.contains("2.5") && !name.contains("2.0")) {
                    list.add(name)
                }
            }
            list.sortedByDescending {
                when {
                    it.contains("3.5") && it.contains("flash") -> 4
                    it.contains("3.1") && it.contains("flash") -> 3
                    it.contains("flash") -> 2
                    else -> 1
                }
            }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun postGemini(
        key: String,
        model: String,
        sysPrompt: String,
        userPrompt: String,
        mediaMimeType: String?,
        mediaBase64: String?,
        useSearch: Boolean,
        useUrlContext: Boolean
    ): Result<String> {
        var conn: HttpURLConnection? = null
        return try {
            val cleanKey = key.replace(Regex("\\s+"), "")
            val cleanModel = URLEncoder.encode(model.trim(), "UTF-8")
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/${cleanModel}:generateContent?key=${URLEncoder.encode(cleanKey, "UTF-8")}"
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = if (!mediaBase64.isNullOrBlank()) 45000 else if (useSearch) 24000 else 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val userParts = JSONArray()
            if (!mediaMimeType.isNullOrBlank() && !mediaBase64.isNullOrBlank()) {
                userParts.put(JSONObject().put("inlineData", JSONObject().apply {
                    put("mimeType", mediaMimeType)
                    put("data", mediaBase64)
                }))
            }
            userParts.put(JSONObject().put("text", userPrompt.ifBlank { "Analise esta midia em portugues claro." }))

            val payload = JSONObject().apply {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", sysPrompt)))
                })
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", userParts)
                }))
                if (useSearch) {
                    val tools = JSONArray().put(JSONObject().put("google_search", JSONObject()))
                    if (useUrlContext) tools.put(JSONObject().put("url_context", JSONObject()))
                    put("tools", tools)
                }
                put("generationConfig", JSONObject().apply {
                    if (!model.contains("hydrogen")) put("temperature", 0.7)
                    put("maxOutputTokens", 1200)
                })
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } } ?: ""
            if (code !in 200..299) {
                val msg = runCatching {
                    JSONObject(body).getJSONObject("error").getString("message")
                }.getOrDefault("Erro $code")
                return Result.failure(Exception("($code) $msg"))
            }
            val root = JSONObject(body)
            val cand = root.getJSONArray("candidates").getJSONObject(0)
            val parts = cand.getJSONObject("content").getJSONArray("parts")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val t = parts.getJSONObject(i).optString("text", "")
                if (t.isNotBlank()) sb.append(t)
            }
            val finalText = sb.toString().trim()
            if (finalText.isBlank()) return Result.failure(Exception("Resposta vazia"))
            val sources = linkedSetOf<String>()
            val chunks = cand.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
            if (chunks != null) {
                for (i in 0 until chunks.length()) {
                    val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                    val uri = web.optString("uri", "").trim()
                    val title = web.optString("title", "").trim().ifBlank { "Fonte" }
                    if (uri.isNotBlank() && sources.size < 3) sources.add("• $title: $uri")
                }
            }
            val out = if (sources.isEmpty()) finalText else "$finalText\n\n🔎 Fontes:\n${sources.joinToString("\n")}"
            Result.success(out)
        } catch (t: Throwable) {
            Result.failure(Exception(t.message ?: "Sem internet"))
        } finally {
            conn?.disconnect()
        }
    }

    private suspend fun callOllama(
        baseUrl: String,
        model: String,
        sysPrompt: String,
        userPrompt: String
    ): Result<String> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val cleanBase = baseUrl.trim().trimEnd('/')
            conn = (URL("$cleanBase/api/chat").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 1500
                readTimeout = 35000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val msgs = JSONArray()
                .put(JSONObject().put("role", "system").put("content", sysPrompt))
                .put(JSONObject().put("role", "user").put("content", userPrompt))
            val payload = JSONObject().apply {
                put("model", model.trim().ifBlank { "gemma3:1b" })
                put("stream", false)
                put("keep_alive", "15m")
                put("options", JSONObject().apply {
                    put("num_ctx", 512)
                    put("num_predict", 120)
                    put("temperature", 0.6)
                })
                put("messages", msgs)
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (code !in 200..299) return@withContext Result.failure(Exception("Erro $code"))
            val obj = JSONObject(body)
            val text = obj.optJSONObject("message")?.optString("content")
                ?: obj.optString("response", "")
            if (text.isBlank()) Result.failure(Exception("Resposta vazia")) else Result.success(text.trim())
        } catch (t: Throwable) {
            Result.failure(Exception(t.message ?: "Ollama desligado"))
        } finally {
            conn?.disconnect()
        }
    }
}
