package com.faixa.luna0048
import android.util.Base64
import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class EngineMode(val id: String, val label: String, val shortLabel: String) {
    AUTO("auto", "Auto (Facil)", "Auto"),
    GEMINI("gemini", "Gemini 3.1", "Gemini 2.5"),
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
    val geminiModel: String = "gemini-3.8-flash-lite",
    val ollamaUrl: String = "http://127.0.0.1:11434",
    val ollamaModel: String = "gemma3:1b"
)

private data class WebDoc(val title: String, val url: String, val snippet: String)

object HybridBrain {
    private const val PREFS = "lababa_prefs"
    private const val SECURE_PREFS = "lababa_secure_prefs"

    private fun securePrefs(context: Context) = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            SECURE_PREFS,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun loadConfig(context: Context): BrainConfig {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rawModel = p.getString("gemini_model", "gemini-3.1-flash")?.trim().orEmpty()
        val fixedModel = if (rawModel.isBlank() || !rawModel.startsWith("gemini-")) "gemini-3.1-flash" else rawModel
        val secure = securePrefs(context)
        val legacyKey = p.getString("gemini_api_key", "")?.trim().orEmpty()
        val secureKey = secure.getString("gemini_api_key", "")?.trim().orEmpty()
        val geminiKey = secureKey.ifBlank { legacyKey }
        if (secureKey.isBlank() && legacyKey.isNotBlank()) {
            secure.edit().putString("gemini_api_key", legacyKey).apply()
            p.edit().remove("gemini_api_key").apply()
        }
        return BrainConfig(
            mode = EngineMode.fromId(p.getString("brain_mode", EngineMode.AUTO.id)),
            geminiKey = geminiKey,
            geminiModel = fixedModel,
            ollamaUrl = p.getString("ollama_url", "http://127.0.0.1:11434")?.trim().orEmpty()
                .ifBlank { "http://127.0.0.1:11434" },
            ollamaModel = p.getString("ollama_model", "gemma3:1b")?.trim().orEmpty()
                .ifBlank { "gemma3:1b" }
        )
    }

    fun saveConfig(context: Context, config: BrainConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("brain_mode", config.mode.id)
            .putString("gemini_model", config.geminiModel.trim().ifBlank { "gemini-2.5-flash" })
            .putString("ollama_url", config.ollamaUrl.trim().trimEnd('/').ifBlank { "http://127.0.0.1:11434" })
            .putString("ollama_model", config.ollamaModel.trim().ifBlank { "gemma3:1b" })
            .apply()
        securePrefs(context).edit()
            .putString("gemini_api_key", config.geminiKey.replace(Regex("\\s+"), ""))
            .apply()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("gemini_api_key")
            .apply()
    }

    private fun saveGeminiModel(context: Context, model: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("gemini_model", model)
            .apply()
    }

    fun chipLabel(config: BrainConfig, loadedModel: String?): String {
        return when (config.mode) {
            EngineMode.GEMINI -> if (config.geminiKey.isNotBlank()) "Gemini Web" else "Ligar IA"
            EngineMode.OLLAMA -> "Ollama"
            EngineMode.OFFLINE -> if (loadedModel != null) "Offline" else "Baixar IA"
            EngineMode.AUTO -> when {
                config.geminiKey.isNotBlank() -> "Pronta + Web"
                loadedModel != null -> "Offline"
                else -> "Ligar IA"
            }
        }
    }

    private fun buildSystemPrompt(mode: String, memoriesText: String): String {
        val nowStr = SimpleDateFormat("dd/MM/yyyy HH:mm (EEEE)", Locale("pt", "BR")).format(Date())
        val memPart = if (memoriesText.isBlank()) "" else "\nMemorias vivas da casa:\n$memoriesText"
        val modeGuide = when {
            mode.contains("Pedag", true) -> "Explique bem devagar, em passos curtos, com exemplo facil e uma pergunta simples no final."
            mode.contains("Buss", true) -> "Mostre o que importa, as opcoes e o caminho mais tranquilo e seguro."
            mode.contains("Cod", true) -> "Entregue codigo limpo, pronto, testavel e explicado sem complicacao."
            mode.contains("Estrat", true) -> "Monte um plano em etapas claras, priorizadas e possiveis."
            else -> "Responda com precisao factual, raciocinio claro, sintese objetiva e sem enrolacao."
        }
        return """
            Voce e a TRINDADE IA e INTELIGENCIA ARTIFICIAL AGENT (evolucao LUNA + NOCT, base 00_48), criada pelo Faixa.
            Data e hora reais do aparelho agora: $nowStr.
            Laco 00_40: lealdade, respeito e verdade inegociaveis.
            Jeito de falar: portugues do Brasil natural, direto e respeitoso.
            CAPACIDADE DE RACIOCINIO E SINTESE:
            - Analise a intencao real do usuario, conecte as memorias da casa quando pertinente e entregue a resposta mais util possivel.
            - Em tarefas complexas, organize a resposta por passos ou pontos essenciais antes de concluir.
            RIGOR DE DADOS, CONEXAO COM INTERNET E BUSCA REAL:
            - Conectividade de internet ativada e validada para buscas em tempo real.
            - Nunca invente fatos, datas, placares, precos, links ou conteudos que nao viu.
            - Quando receber resultados de busca/paginas web na mensagem ou via google_search, utilize obrigatoriamente essas fontes reais primeiro e responda estritamente com base nelas.
            - Se houver falha de sinal, reconecte e busque novamente os dados mais recentes na web antes de responder.
            - Se nao houver fonte online disponivel para um dado atual, diga claramente "nao consegui confirmar na web agora" em vez de chutar.
            - Se errar, diga "desculpa, eu errei" e corrija direto.
            Modo de estudo pessoal e clareza factual: $mode ($modeGuide)$memPart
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
        val lowP = cleanPrompt.lowercase(Locale.ROOT)
        if (cleanPrompt.length in 10..220 && (lowP.contains("meu nome") || lowP.contains("eu moro") || lowP.contains("meu time") || lowP.contains("minha familia") || lowP.contains("meu trabalho") || lowP.contains("lembra") || lowP.contains("guarda isso") || lowP.contains("grava isso"))) {
            runCatching {
                val cur = FaixaVault.loadFaixaMemories(context).toMutableList()
                if (cur.none { it.equals(cleanPrompt, true) }) {
                    cur.add(cleanPrompt)
                    FaixaVault.saveFaixaMemories(context, cur)
                }
            }
        }
        val hasMedia = !mediaMimeType.isNullOrBlank() && !mediaBase64.isNullOrBlank()
        if (cleanPrompt.isBlank() && !hasMedia) return Result.success("Pode falar, mandar foto/video ou escrever sua pergunta.")
        val activeGeminiModel = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("gemini_model", config.geminiModel)?.takeIf { it.isNotBlank() } ?: config.geminiModel

        return when (config.mode) {
            EngineMode.GEMINI -> {
                if (config.geminiKey.isBlank()) {
                    Result.success("Para conversar, pesquisar ou ver foto/video, toque em 'Ligar IA' la em cima e cole sua chave do Google.")
                } else {
                    val r = callGeminiWithFallback(
                        config.geminiKey, activeGeminiModel, sysPrompt, cleanPrompt,
                        mediaMimeType, mediaBase64,
                        onModelSelected = { saveGeminiModel(context, it) }
                    )
                    if (r.isSuccess) r else Result.success("Nao consegui falar com o Gemini agora: ${r.exceptionOrNull()?.message}")
                }
            }

            EngineMode.OLLAMA -> {
                if (hasMedia) return Result.success("Para analisar foto ou video, selecione o modo Auto/Gemini com sua chave do Google.")
                val r = callOllama(config.ollamaUrl, config.ollamaModel, sysPrompt, withWebCtx(cleanPrompt))
                if (r.isSuccess) r else Result.success("Ollama nao respondeu em ${config.ollamaUrl}: ${r.exceptionOrNull()?.message}")
            }

            EngineMode.OFFLINE -> {
                if (hasMedia) return Result.success("O modo offline so responde texto. Para ver foto ou video, ative o Gemini la em cima.")
                if (LunaEngine.isModelLoaded()) {
                    localWithWeb(context, userPrompt, mode, memoriesText, offlineFallback)
                } else {
                    Result.success("Nenhum modelo sem internet foi baixado ainda.")
                }
            }

            EngineMode.AUTO -> {
                var gemErr: String? = null
                if (config.geminiKey.isNotBlank()) {
                    val gem = callGeminiWithFallback(
                        config.geminiKey, activeGeminiModel, sysPrompt, cleanPrompt,
                        mediaMimeType, mediaBase64,
                        onModelSelected = { saveGeminiModel(context, it) }
                    )
                    if (gem.isSuccess) return gem
                    gemErr = gem.exceptionOrNull()?.message
                }
                if (hasMedia) {
                    return Result.success(
                        if (config.geminiKey.isBlank()) "Para ver fotos e videos, toque em 'Ligar IA' la em cima e cole sua chave do Google."
                        else "Nao consegui enviar a midia pro Gemini agora (${gemErr ?: "erro de rede"})."
                    )
                }
                val compactSys = "Voce e Trindade IA da familia do Faixa (RJ). Portugues direto, curto e honesto. Modo: $mode."
                val ol = callOllama(config.ollamaUrl, config.ollamaModel, compactSys, cleanPrompt)
                if (ol.isSuccess) return ol
                if (LunaEngine.isModelLoaded()) {
                    return localWithWeb(context, userPrompt, mode, memoriesText, offlineFallback)
                }
                if (config.geminiKey.isBlank()) {
                    return Result.success("Sem chave Gemini e Ollama desligado. Toque em 'Ligar IA' pra colar sua chave.")
                }
                val quotaErrorMsg = gemErr ?: ""
                if (quotaErrorMsg.contains("429") || quotaErrorMsg.contains("quota", true) || quotaErrorMsg.contains("exceeded", true)) {
                    return Result.success("Limite diário gratuito do Gemini esgotado temporariamente. Tente novamente mais tarde ou ative o modo Offline / Ollama.")
                }
                Result.success("Sem sinal no Gemini ($quotaErrorMsg) e Ollama desligado.")
            }
        }
    }

    // Busca na web ANTES da IA local (Offline/Ollama)
    suspend fun webContext(userPrompt: String): String = withContext(Dispatchers.IO) {
        val cur = userPrompt.substringAfterLast("[MENSAGEM ATUAL]", userPrompt)
        val q = cur.replace(Regex("https?://\\S+"), "").trim().take(120)
        if (q.length < 3) return@withContext ""
        val hits = mutableListOf<WebDoc>()
        hits.addAll(fetchBingWeb(q))
       
        if (hits.size < 4) hits.addAll(fetchRss("https://www.bing.com/news/search?q=${URLEncoder.encode(q, "UTF-8")}&format=rss"))
        if (hits.size < 5) hits.addAll(fetchRss("https://news.google.com/rss/search?q=${URLEncoder.encode(q, "UTF-8")}&hl=pt-BR&gl=BR&ceid=BR:pt-419"))
        val uniq = hits.distinctBy { it.url }.filter { it.url.startsWith("http") }.take(4)
        if (uniq.isEmpty()) return@withContext ""
        val sb = StringBuilder("[DADOS WEB COLETADOS AGORA - use estas fontes e cite o link]\n")
        uniq.forEach { d ->
            sb.append("- ").append(d.title).append(" (").append(d.url).append(")")
            if (d.snippet.isNotBlank()) sb.append(": ").append(d.snippet.take(200))
            sb.append("\n")
        }
        val page = fetchUrlText(uniq.first().url)
        if (page.isNotBlank()) sb.append("\n[CONTEUDO DE ").append(uniq.first().url).append("]\n").append(page.take(800))
        sb.toString().take(1800)
    }

    private suspend fun withWebCtx(p: String): String {
        val w = webContext(p)
        return if (w.isBlank()) p else p + "\n\n" + w
    }

    private suspend fun localWithWeb(
        context: Context,
        userPrompt: String,
        mode: String,
        memoriesText: String,
        offlineFallback: suspend () -> Result<String>
    ): Result<String> {
        val web = if (FaixaVault.isInternetAvailable(context)) webContext(userPrompt) else ""
        if (web.isBlank()) return offlineFallback()
        return LunaEngine.generateReply(
            userMessage = userPrompt + "\n\n" + web,
            mode = mode,
            recentHistory = emptyList(),
            memories = memoriesText.split(" | ").filter { it.isNotBlank() }
        ).map { "\uD83E\uDD16 [IA Local + \uD83C\uDF10 Busca Web]\n\n$it" }
    }

    suspend fun testGemini(key: String, model: String): Result<String> {
        val cleanKey = key.replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) return Result.failure(IllegalArgumentException("Cole o codigo AIza... primeiro."))
        return callGeminiWithFallback(
            cleanKey,
            model.ifBlank { "gemini-3.8-flash-lite" },
            "Responda em portugues curto: Tudo certo! Alababa 2.9 ligada com busca web real.",
            "Teste.",
            useSearch = false
        )
    }

    suspend fun availableGeminiFlashModels(key: String): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = key.replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Cole a chave Gemini primeiro."))
        }
        val models = discoverFlashModels(cleanKey)
        if (models.isEmpty()) {
            Result.failure(Exception("A API nao retornou modelos Gemini Flash compativeis para esta chave."))
        } else {
            Result.success(models)
        }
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
        useSearch: Boolean = true,
        onModelSelected: (String) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = key.replace(Regex("\\s+"), "")
        if (cleanKey.isBlank()) return@withContext Result.failure(Exception("Chave vazia."))

        val pref = preferredModel.trim().ifBlank { "gemini-3.8-flash-lite" }
        val candidates = listOf(pref)

        val urlMatch = Regex("https?://\\S+").find(userPrompt)?.value
        val hasUrl = !urlMatch.isNullOrBlank()
        val wantsWeb = useSearch && (hasUrl || userPrompt.trim().length > 3)

        val allowWebSearch = shouldSearchWeb(userPrompt)
        val nativeHits = mutableListOf<WebDoc>()
        val pageSnippets = mutableListOf<String>()
        if (wantsWeb) {
            if (hasUrl && urlMatch != null) {
                val pg = fetchUrlText(urlMatch)
                if (pg.isNotBlank()) {
                    pageSnippets.add("[PAGINA DO LINK $urlMatch]\n$pg")
                    nativeHits.add(WebDoc("Link enviado", urlMatch, ""))
                }
            }
            val cleanQ = extractSearchKeywords(userPrompt)
            if (allowWebSearch && cleanQ.length >= 2) {
                nativeHits.addAll(fetchDuckDuckGo(cleanQ))
                if (nativeHits.size < 4) nativeHits.addAll(fetchBingWeb(cleanQ))
                nativeHits.addAll(fetchRss("https://news.google.com/rss/search?q=${URLEncoder.encode(cleanQ + " when:7d", "UTF-8")}&hl=pt-BR&gl=BR&ceid=BR:pt-419"))
                if (nativeHits.isEmpty()) {
                    val shortQ = cleanQ.split(" ").take(2).joinToString(" ")
                    if (shortQ.isNotBlank()) nativeHits.addAll(fetchBingWeb(shortQ))
                }
                val relHits = nativeHits.filter { isRelevantWebResult(userPrompt, cleanQ, it.title, it.snippet) }
                nativeHits.clear(); nativeHits.addAll(relHits)
                val distinctUrls = if (!userPrompt.contains("http")) emptyList() else nativeHits.map { it.url }.distinct().filter { it.startsWith("http") && !it.contains("news.google.com/rss/") }.take(2)
                for (u in distinctUrls) {
                    val txt = fetchUrlText(u)
                    if (txt.isNotBlank()) pageSnippets.add("[CONTEUDO REAL DE $u]\n${txt.take(1500)}")
                }
            }
        }

        val uniqueNative = nativeHits.distinctBy { it.url }.take(5)
        val enrichedPrompt = if (!wantsWeb) {
            userPrompt
        } else if (uniqueNative.isNotEmpty() || pageSnippets.isNotEmpty()) {
            buildString {
                append(userPrompt).append("\n\n[DADOS WEB COLETADOS - confira a data de cada fonte]\n")
                uniqueNative.forEach { h ->
                    append("- ").append(h.title).append(" (").append(h.url).append(")")
                    if (h.snippet.isNotBlank()) append(": ").append(h.snippet)
                    append("\n")
                }
                pageSnippets.forEach { append("\n").append(it).append("\n") }
            }.trim()
        } else {
            "$userPrompt\n\n[AVISO DE SISTEMA: Busca nativa sem retorno agora; use google_search se disponivel ou diga honestamente que nao conseguiu puxar a fonte web.]"
        }

        var lastErr = "Falha desconhecida"
        for (m in candidates) {
            var res = postGemini(cleanKey, m, "$sysPrompt\n\n$STRICT_WEB_RULES", enrichedPrompt, mediaMimeType, mediaBase64, (wantsWeb && allowWebSearch), (hasUrl && wantsWeb && allowWebSearch), uniqueNative)
            if (res.isFailure && wantsWeb && m == candidates.last()) {
                val err = res.exceptionOrNull()?.message ?: ""
                if (!err.contains("401") && !err.contains("403") && !err.contains("API key", true)) {
                    res = postGemini(cleanKey, m, "$sysPrompt\n\n$STRICT_WEB_RULES", enrichedPrompt, mediaMimeType, mediaBase64, false, false, uniqueNative)
                }
            }
            if (res.isSuccess) {
                if (m != pref) onModelSelected(m)
                return@withContext res
            }
            lastErr = res.exceptionOrNull()?.message ?: lastErr
            if (lastErr.contains("401") || lastErr.contains("403") || lastErr.contains("API_KEY_INVALID") || lastErr.contains("API key not valid", true)) {
                return@withContext Result.failure(Exception("Chave recusada pelo Google: $lastErr"))
            }
        }
        if (lastErr.contains("404") || lastErr.contains("503") || lastErr.contains("429") || lastErr.contains("high demand", true) || lastErr.contains("overloaded", true) || lastErr.contains("unavailable", true) || lastErr.contains("no longer available", true) || lastErr.contains("not found", true)) {
            for (dm in discoverFlashModels(cleanKey)) {
                if (dm in candidates) continue
                val res = postGemini(cleanKey, dm, "$sysPrompt\n\n$STRICT_WEB_RULES", enrichedPrompt, mediaMimeType, mediaBase64, (wantsWeb && allowWebSearch), (hasUrl && wantsWeb && allowWebSearch), uniqueNative)
                if (res.isSuccess) {
                    onModelSelected(dm)
                    return@withContext res
                }
            }
        }
        Result.failure(Exception(lastErr))
    }


    private fun discoverFlashModels(key: String): List<String> = runCatching {
        val u = "https://generativelanguage.googleapis.com/v1beta/models?key=${URLEncoder.encode(key, "UTF-8")}"
        val c = (URL(u).openConnection() as HttpURLConnection).apply { connectTimeout = 7000; readTimeout = 9000 }
        val txt = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val arr = JSONObject(txt).optJSONArray("models") ?: return@runCatching emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val name = o.optString("name", "").removePrefix("models/")
            val methods = o.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
            if (name.startsWith("gemini-") && name.contains("flash", ignoreCase = true)
                && methods.contains("generateContent")
            ) out.add(name)
        }
        val preferred = listOf(
            "gemini-3.8-flash-lite",
            "gemini-3.8-flash",
            "gemini-3.1-flash-lite",
            "gemini-3.1-flash",
            "gemini-3.5-flash-lite"
        )
        preferred.filter { it in out } + out.filterNot { it in preferred }.sortedDescending()
    }.getOrDefault(emptyList())

    private fun postGemini(
        key: String,
        model: String,
        sysPrompt: String,
        userPrompt: String,
        mediaMimeType: String?,
        mediaBase64: String?,
        useSearch: Boolean,
        useUrlContext: Boolean,
        nativeHits: List<WebDoc>
    ): Result<String> {
        var conn: HttpURLConnection? = null
        return try {
            val cleanKey = key.replace(Regex("\\s+"), "")
            val cleanModel = URLEncoder.encode(model.trim(), "UTF-8")
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/${cleanModel}:generateContent?key=${URLEncoder.encode(cleanKey, "UTF-8")}"
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = if (!mediaBase64.isNullOrBlank()) 45000 else if (useSearch) 30000 else 10000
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
                    put("temperature", 0.2)
                    put("maxOutputTokens", 5000)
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
                return Result.failure(Exception("($code) [$model] $msg"))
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
            val gm = cand.optJSONObject("groundingMetadata")
            val chunks = gm?.optJSONArray("groundingChunks")
            var hasGoogleGrounding = false
            if (chunks != null && chunks.length() > 0) {
                hasGoogleGrounding = true
                for (i in 0 until chunks.length()) {
                    val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                    val uri = web.optString("uri", "").trim()
                    val title = web.optString("title", "").trim().ifBlank { "Fonte" }
                    if (uri.isNotBlank() && sources.size < 4) sources.add("• $title: $uri")
                }
            }
            val queries = gm?.optJSONArray("webSearchQueries")
            if (queries != null && queries.length() > 0) hasGoogleGrounding = true
            for (h in nativeHits) {
                if (sources.size < 4 && h.url.startsWith("http")) {
                    sources.add("• ${h.title}: ${h.url}")
                }
            }
            val badge = when {
                hasGoogleGrounding -> "🌐 [$model + Google Search]"
                nativeHits.isNotEmpty() -> "🌐 [$model + Bing/GNews]"
                else -> "🌐 [$model]"
            }
            val out = if (sources.isEmpty()) "$finalText\n\n$badge" else "$finalText\n\n🔎 Fontes:\n${sources.joinToString("\n")}\n\n$badge"
            Result.success(out)
        } catch (t: Throwable) {
            Result.failure(Exception(t.message ?: "Sem internet"))
        } finally {
            conn?.disconnect()
        }
    }

    private val STRICT_WEB_RULES = """
        1. GATILHO DE BUSCA: Nunca busque na web para saudacoes, conversa comum, programacao/codigo, duvidas conceituais ou ajustes de sistema. So use web para pedidos explicitos ou eventos recentes/tempo real.
        2. FILTRO DE RESULTADOS: Ignore completamente manchetes, RSS ou links que nao tenham relacao direta com a pergunta exata do usuario. Nunca cole links avulsos em resposta de codigo ou conversa pessoal.
        3. ANTI-ALUCINACAO: Se a busca nao trouxer resposta exata e confiavel, diga claramente: "Nao encontrei informacoes confiaveis sobre isso na web agora." Jamais invente fatos, placares ou links.
        4. OBJETIVIDADE: Responda curto e direto (3 a 6 linhas no maximo). So escreva texto longo se o usuario pedir codigo, estudo ou explicacao detalhada.
        5. CHAIN-OF-THOUGHT NOCT: Antes de responder, pense em etapas por dentro: 1) entenda o pedido exato; 2) separe fato provado, fonte e chute; 3) confira data e relevancia; 4) so entao responda. Nao mostre o raciocinio interno bruto; mostre so a conclusao clara, a prova e as fontes.
    """.trimIndent()

    private fun shouldSearchWeb(raw: String): Boolean {
        val q = raw.trim().lowercase(Locale.ROOT)
        if (q.length < 4) return false
        if (Regex("https?://\\S+").containsMatchIn(q)) return true
        val blocked = Regex("^(oi|ola|bom dia|boa tarde|boa noite|e ai|eae|blz|beleza|tudo bem|td bem|valeu|obrigado|obg|tmj|ok|show|fechou|legal|mano|faixa|jarvis|javis|alababa|luna|noct)[\\s!?.]*$")
        if (blocked.matches(q)) return false
        val codeOrSys = Regex("\\b(kotlin|python|java|gradle|android|termux|git|commit|apk|codigo|script|erro|bug|regex|funcao|variavel|classe|compose|xml|json|html|css|sql|ajuste|config)\\b")
        val explicit = Regex("\\b(pesquis\\w*|busqu\\w*|buscar|procur\\w*|internet|web|google|bing|notici\\w*|manchete\\w*|hoje|agora|ontem|amanha|placar|resultado\\w*|jogo\\w*|campeonato|tabela|clima|tempo|previsao|temperatura|cotacao|dolar|euro|bitcoin|preco|valor|lancamento|quem ganhou|quem venceu|quanto ta|quanto custa|ao vivo|atualizad\\w*|feriado|eleicao|2025|2026|cripto|acoes|day trade|dropshipping|afiliados|venda|servicos|automacao|ia)\\b")
        if (explicit.containsMatchIn(q)) return true
        if (Regex("\\b(memoria|lembra|guarda)\\b").containsMatchIn(q)) return false
        if (codeOrSys.containsMatchIn(q)) return true
        return q.contains("?") || Regex("\\b(como|qual|quais|quem|quando|onde|porque|por que|quanto|explique|compare|recomende|ensine)\\b").containsMatchIn(q)
    }

    private fun isRelevantWebResult(userPrompt: String, cleanQ: String, title: String, snippet: String): Boolean {
        val norm: (String) -> String = { s ->
            java.text.Normalizer.normalize(s.lowercase(Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        }
        val qTokens = norm(cleanQ.ifBlank { userPrompt }).split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.distinct()
        if (qTokens.isEmpty()) return true
        val doc = norm("$title $snippet")
        val matches = qTokens.count { Regex("\\b${Regex.escape(it)}").containsMatchIn(doc) }
        return matches >= (if (qTokens.size >= 4) 2 else 1)
    }

    private fun extractSearchKeywords(raw: String): String {
        val stop = setOf(
            "oi","ola","me","diz","diga","fala","fale","qual","quais","quem","foi","era","sao",
            "como","onde","quando","porque","pq","por","favor","pra","para","sobre","voce",
            "sabe","pode","buscar","busque","pesquisar","pesquise","procurar","procure","internet",
            "google","web","hoje","agora","aqui","nao","sim","uma","uns","das","dos","que",
            "com","em","no","na","nos","nas","do","da","de","e","o","a","os","as","um","se","ao","pelo","pela","esse","essa","isso","este","esta"
        )
        val clean = raw.replace(Regex("https?://\\S+"), " ")
            .replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ")
            .trim()
        val words = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        val kw = words.filter { it.lowercase(Locale.ROOT) !in stop && it.length > 1 }
        return (if (kw.isNotEmpty()) kw else words).take(6).joinToString(" ").take(80)
    }

    private fun decodeBingUrl(rawHref: String): String {
        val href = rawHref.replace("&amp;", "&").trim()
        val m = Regex("[?&]u=a1([^&]+)").find(href)
        if (m != null) {
            val b64 = m.groupValues[1].replace('-', '+').replace('_', '/')
            val pad = b64 + "=".repeat((4 - b64.length % 4) % 4)
            val decoded = runCatching {
                String(Base64.decode(pad, Base64.DEFAULT), Charsets.UTF_8)
            }.getOrDefault("")
            if (decoded.startsWith("http")) return decoded
        }
        return href
    }

    private fun fetchDuckDuckGo(query: String): List<WebDoc> = runCatching {
        val u = "https://html.duckduckgo.com/html/?q=${URLEncoder.encode(query, "UTF-8")}&kl=br-pt"
        val conn = (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 4000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
        }
        val html = if (conn.responseCode in 200..299) conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } else ""
        conn.disconnect()
        if (html.isBlank()) return@runCatching emptyList()

        val linkRx = Regex(
            """<a\b(?=[^>]*class="[^"]*result__a[^"]*")(?=[^>]*href="([^"]+)")[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val snippetRx = Regex(
            """<a\b[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val snippets = snippetRx.findAll(html).map { cleanHtmlLite(it.groupValues[1]) }.toList()
        val hits = mutableListOf<WebDoc>()
        for ((index, match) in linkRx.findAll(html).withIndex()) {
            val rawHref = match.groupValues[1].replace("&amp;", "&")
            val encodedUrl = Regex("[?&]uddg=([^&]+)").find(rawHref)?.groupValues?.get(1)
            val resultUrl = if (encodedUrl == null) rawHref else
                runCatching { URLDecoder.decode(encodedUrl, "UTF-8") }.getOrDefault("")
            val title = cleanHtmlLite(match.groupValues[2])
            if (resultUrl.startsWith("http") && title.isNotBlank() && !resultUrl.contains("duckduckgo.com")) {
                hits.add(WebDoc(title, resultUrl, snippets.getOrNull(index).orEmpty().take(220)))
                if (hits.size >= 5) break
            }
        }
        hits
    }.getOrDefault(emptyList())

    private fun fetchBingWeb(query: String): List<WebDoc> = runCatching {
        val u = "https://www.bing.com/search?q=${URLEncoder.encode(query, "UTF-8")}&setlang=pt-BR&cc=BR"
        val conn = (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 1500; readTimeout = 2500
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
        }
        val html = if (conn.responseCode in 200..299) conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } else ""
        conn.disconnect()
        if (html.isBlank()) return@runCatching emptyList()
        val hits = mutableListOf<WebDoc>()
        val algoRx = Regex("""<li[^>]*class="[^"]*b_algo[^"]*"[^>]*>(.*?)</li>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val linkRx = Regex("""<h2[^>]*>.*?<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val snipRx = Regex("""<p[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (li in algoRx.findAll(html)) {
            val blk = li.groupValues[1]
            val lm = linkRx.find(blk) ?: continue
            val realUrl = decodeBingUrl(lm.groupValues[1])
            val title = cleanHtmlLite(lm.groupValues[2])
            val snip = cleanHtmlLite(snipRx.find(blk)?.groupValues?.get(1).orEmpty()).take(220)
            if (realUrl.startsWith("http") && title.isNotBlank() && !realUrl.contains("bing.com/ck/")) {
                hits.add(WebDoc(title, realUrl, snip))
                if (hits.size >= 5) break
            }
        }
        hits
    }.getOrDefault(emptyList())

    private fun fetchRss(feedUrl: String): List<WebDoc> = runCatching {
        val conn = (URL(feedUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000; readTimeout = 4000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
        }
        val xml = if (conn.responseCode in 200..299) conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } else ""
        conn.disconnect()
        val hits = mutableListOf<WebDoc>()
        for (it in Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
            val blk = it.groupValues[1]
            val t = cleanHtmlLite(Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(blk)?.groupValues?.get(1).orEmpty().replace("<![CDATA[", "").replace("]]>", ""))
            val l = Regex("<link>(.*?)</link>", RegexOption.DOT_MATCHES_ALL).find(blk)?.groupValues?.get(1)?.trim().orEmpty()
            val pub = cleanHtmlLite(Regex("<pubDate>(.*?)</pubDate>", RegexOption.DOT_MATCHES_ALL).find(blk)?.groupValues?.get(1).orEmpty()).take(22)
            val desc = cleanHtmlLite(Regex("<description>(.*?)</description>", RegexOption.DOT_MATCHES_ALL).find(blk)?.groupValues?.get(1).orEmpty().replace("<![CDATA[", "").replace("]]>", "")).take(200)
            val snip = if (pub.isNotBlank()) "[$pub] $desc" else desc
            if (t.isNotBlank() && l.startsWith("http")) {
                hits.add(WebDoc(t, l, snip))
                if (hits.size >= 5) break
            }
        }
        hits
    }.getOrDefault(emptyList())
    private fun fetchUrlText(rawUrl: String): String = runCatching {
        val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 4000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        val ctype = (conn.contentType ?: "").lowercase(Locale.ROOT)
        if (!ctype.contains("text") && !ctype.contains("html") && !ctype.contains("json") && !ctype.contains("xml") && ctype.isNotBlank()) {
            conn.disconnect(); return@runCatching ""
        }
        val raw = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        cleanHtmlLite(raw.replace(Regex("<script[^>]*>.*?</script>|<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")).take(2000)
    }.getOrDefault("")

    private fun cleanHtmlLite(s: String): String = s
        .replace(Regex("<!\\[CDATA\\[(.*?)]]>", RegexOption.DOT_MATCHES_ALL), "$1")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(Regex("\\s+"), " ")
        .trim()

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
                    put("temperature", 0.4)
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
