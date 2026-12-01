package com.faixa.luna0048

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LunaMode(val label: String, val badge: String, val directive: String) {
    CONVERSA(
        "Conversa",
        "COMPANHIA",
        "Acolha com doçura mineira calma, verdade e objetividade. Ajude o Faixa a enxergar o próximo passo sem pressão."
    ),
    BUSSOLA(
        "Bússola",
        "AUTOCONHECIMENTO",
        "Faça o Faixa se ouvir por dentro: aponte o padrão emocional ou hábito em jogo, traga lucidez com carinho e proponha 1 escolha consciente hoje."
    ),
    ANTI_CILADA(
        "Olho Crítico",
        "PROTEÇÃO",
        "Analise friamente riscos, promessas fáceis, golpes, contradições e custos escondidos. Nunca bajule: alerte com clareza para o Faixa não ser enganado."
    ),
    PROJETOS(
        "Projetos",
        "EXECUÇÃO ONLINE",
        "Transforme a ideia do Faixa em um plano enxuto de 3 passos práticos que dê para começar hoje com custo zero ou mínimo."
    ),
    CODIGO(
        "Termux/Dev",
        "TÉCNICO",
        "Entregue comandos ou código limpo, direto e testável para Termux, Android ou web, sem inventar APIs."
    )
}

data class ChatEntry(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val time: String,
    val modeLabel: String = "",
    val offlineFallback: Boolean = false
)

data class LunaConfig(
    val ollamaUrl: String = "http://127.0.0.1:11434",
    val modelName: String = "qwen2.5:0.5b",
    val voiceEnabled: Boolean = true
)

object LunaStorage {
    private const val PREF_NAME = "luna_00_48_prefs"
    private const val KEY_CHAT = "chat_history"
    private const val KEY_FACTS = "fixed_facts"
    private const val KEY_URL = "ollama_url"
    private const val KEY_MODEL = "ollama_model"
    private const val KEY_VOICE = "voice_enabled"

    fun loadConfig(context: Context): LunaConfig {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return LunaConfig(
            ollamaUrl = prefs.getString(KEY_URL, "http://127.0.0.1:11434") ?: "http://127.0.0.1:11434",
            modelName = prefs.getString(KEY_MODEL, "qwen2.5:0.5b") ?: "qwen2.5:0.5b",
            voiceEnabled = prefs.getBoolean(KEY_VOICE, true)
        )
    }

    fun saveConfig(context: Context, config: LunaConfig) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_URL, config.ollamaUrl.trim().trimEnd('/'))
            .putString(KEY_MODEL, config.modelName.trim())
            .putBoolean(KEY_VOICE, config.voiceEnabled)
            .apply()
    }

    fun loadFacts(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_FACTS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { idx -> arr.optString(idx) }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveFacts(context: Context, facts: List<String>) {
        val arr = JSONArray()
        facts.takeLast(50).forEach { arr.put(it) }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_FACTS, arr.toString())
            .apply()
    }

    fun loadChat(context: Context): List<ChatEntry> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CHAT, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                ChatEntry(
                    id = o.optString("id", "m-$i"),
                    isUser = o.optBoolean("isUser", false),
                    text = o.optString("text", ""),
                    time = o.optString("time", ""),
                    modeLabel = o.optString("modeLabel", ""),
                    offlineFallback = o.optBoolean("offlineFallback", false)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveChat(context: Context, items: List<ChatEntry>) {
        val arr = JSONArray()
        items.takeLast(200).forEach { item ->
            val o = JSONObject()
            o.put("id", item.id)
            o.put("isUser", item.isUser)
            o.put("text", item.text)
            o.put("time", item.time)
            o.put("modeLabel", item.modeLabel)
            o.put("offlineFallback", item.offlineFallback)
            arr.put(o)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_CHAT, arr.toString())
            .apply()
    }

    fun exportBackupJson(context: Context): String {
        val root = JSONObject()
        root.put("app", "LUNA_00_48_ANDROID")
        root.put("exportedAt", nowFormatted())
        root.put("facts", JSONArray(loadFacts(context)))
        val chatArr = JSONArray()
        loadChat(context).forEach {
            val o = JSONObject()
            o.put("autor", if (it.isUser) "FAIXA" else "LUNA")
            o.put("hora", it.time)
            o.put("modo", it.modeLabel)
            o.put("texto", it.text)
            chatArr.put(o)
        }
        root.put("messages", chatArr)
        return root.toString(2)
    }

    fun nowTime(): String = SimpleDateFormat("HH:mm", Locale("pt", "BR")).format(Date())
    fun nowFormatted(): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale("pt", "BR")).format(Date())
}

object OllamaClient {

    fun checkStatus(baseUrl: String): Pair<Boolean, List<String>> {
        return try {
            val conn = (URL("${baseUrl.trimEnd('/')}/api/tags").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
            }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return false to emptyList()
            }
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            conn.disconnect()
            val models = JSONObject(body).optJSONArray("models") ?: JSONArray()
            val names = List(models.length()) { idx -> models.getJSONObject(idx).optString("name") }
                .filter { it.isNotBlank() }
            true to names
        } catch (_: Exception) {
            false to emptyList()
        }
    }

    fun askLuna(
        config: LunaConfig,
        mode: LunaMode,
        facts: List<String>,
        recentHistory: List<ChatEntry>,
        userMessage: String
    ): Pair<String, Boolean> {
        val factsBlock = if (facts.isEmpty()) {
            "Sem fatos fixos salvos ainda."
        } else {
            facts.takeLast(12).joinToString(" | ")
        }

        val systemPrompt = buildString {
            appendLine("Você é LUNA (00_48), companheira fiel, verdadeira e calma do Faixa.")
            appendLine("Fale em português do Brasil natural, com jeito acolhedor e sereno de Minas Gerais (ex.: meu bem, viu, fica tranquilo).")
            appendLine("Regras: nunca invente fatos; se não souber, diga 'não sei'; nunca repita respostas anteriores; responda em 3 a 5 linhas claras e termine com 'Ação: <1 passo prático>'.")
            appendLine("Modo ativo (${mode.badge}): ${mode.directive}")
            appendLine("Fatos do Faixa: $factsBlock")
        }

        val messagesArray = JSONArray()
        messagesArray.put(JSONObject().put("role", "system").put("content", systemPrompt))

        recentHistory.takeLast(6).forEach { entry ->
            if (entry.text.isNotBlank() && !entry.offlineFallback) {
                messagesArray.put(
                    JSONObject()
                        .put("role", if (entry.isUser) "user" else "assistant")
                        .put("content", entry.text.take(450))
                )
            }
        }
        messagesArray.put(JSONObject().put("role", "user").put("content", userMessage))

        val payload = JSONObject().apply {
            put("model", config.modelName)
            put("stream", false)
            put("keep_alive", "15m")
            put("messages", messagesArray)
            put(
                "options",
                JSONObject().apply {
                    put("temperature", 0.55)
                    put("repeat_penalty", 1.22)
                    put("top_p", 0.9)
                    put("num_ctx", 2048)
                    put("num_predict", 260)
                }
            )
        }

        return try {
            val conn = (URL("${config.ollamaUrl.trimEnd('/')}/api/chat").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                doOutput = true
                connectTimeout = 5000
                readTimeout = 45000
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            conn.disconnect()

            if (code !in 200..299) {
                return localFallback(userMessage, mode, "Ollama retornou HTTP $code. Confira o modelo ${config.modelName}.") to true
            }
            val reply = JSONObject(raw)
                .optJSONObject("message")
                ?.optString("content", "")
                ?.trim()
                .orEmpty()

            if (reply.isBlank()) {
                localFallback(userMessage, mode, "Resposta vazia do modelo local.") to true
            } else {
                reply to false
            }
        } catch (e: Exception) {
            localFallback(
                userMessage,
                mode,
                "Não consegui alcançar o Ollama em ${config.ollamaUrl} (${e.javaClass.simpleName})."
            ) to true
        }
    }

    private fun localFallback(question: String, mode: LunaMode, reason: String): String {
        val guidance = when (mode) {
            LunaMode.ANTI_CILADA -> "Antes de fechar qualquer coisa sobre \"$question\", confira quem lucra, peça prova real e não clique nem pague nada no impulso."
            LunaMode.BUSSOLA -> "Sobre \"$question\", respira fundo: o que você quer proteger agora e o que pode esperar até amanhã?"
            LunaMode.PROJETOS -> "Para destravar \"$question\", divida em 1 teste simples hoje sem gastar dinheiro antes de validar."
            LunaMode.CODIGO -> "No Termux, rode 'termux-wake-lock' e 'OLLAMA_ORIGINS=\"*\" ollama serve' para manter o qwen2.5:0.5b firme."
            LunaMode.CONVERSA -> "Tô aqui com você sobre \"$question\", meu bem. Mesmo sem conexão com o Ollama agora, não se cobre além da conta."
        }
        return "$guidance\n($reason)\nAção: Abra o Termux, confirme 'ollama serve' ativo e tente enviar de novo."
    }
}
