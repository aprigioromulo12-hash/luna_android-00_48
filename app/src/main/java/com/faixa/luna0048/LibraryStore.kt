package com.faixa.luna0048

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class LibraryItem(
    val id: String,
    val title: String,
    val category: String,
    val content: String
)

object LibraryStore {
    private const val PREFS = "lababa_library"
    private const val KEY = "items_json_v2"

    private fun defaults(): List<LibraryItem> = listOf(
        LibraryItem("lib_m1", "🧠 Mente Fria sob Pressao", "Mente Forte", "Me explique como aplicar o principio estoico de separar o que eu controlo do que eu nao controlo em um problema real de hoje, em 3 passos praticos:"),
        LibraryItem("lib_m2", "🛡️ Detector de Mentira e Ilusao", "Mente Forte", "Me ensine a checar se uma informacao, promessa ou noticia e real ou furada usando 4 perguntas criticas simples:"),
        LibraryItem("lib_h1", "📜 Manuscritos do Mar Morto (Historia Real)", "Historia Antiga", "Conte a historia real e documentada dos Manuscritos do Mar Morto (Qumran): o que foram, quando foram descobertos e o que revelaram sobre textos biblicos antigos, sem inventar nada:"),
        LibraryItem("lib_h2", "📖 Textos Antigos Fora da Biblia Comum", "Historia Antiga", "Explique com base historica real o que sao os textos apocrifos antigos (como o Livro de Enoque e os textos de Nag Hammadi), por que nao entraram no canone comum e o que historiadores sabem deles:"),
        LibraryItem("lib_c1", "🧠 Tesla e a Corrente Alternada", "Ciencia Real", "Explique de forma clara como Nikola Tesla mudou o mundo com a corrente alternada e qual e a licao pratica disso para quem cria projetos do zero:"),
        LibraryItem("lib_c2", "🔬 Ibn al-Haytham e o Metodo Cientifico", "Ciencia Real", "Conte quem foi Ibn al-Haytham na historia real da ciencia e como o metodo dele de testar na pratica evita cair em conversa fiada:"),
        LibraryItem("lib_1", "🕊️ Responder sem Briga", "Familia", "Me ajude a responder essa mensagem com calma, respeito e sem briga, mantendo a paz na familia:"),
        LibraryItem("lib_2", "🤝 Acalmar e Resolver", "Familia", "Teve uma discussao aqui em casa. Me ajude a enxergar os dois lados com calma e achar uma saida de paz:"),
        LibraryItem("lib_3", "👴 Explicar Bem Simples", "Facil", "Explique isso com palavras bem faceis, letras claras e passos bem curtos para qualquer pessoa entender:"),
        LibraryItem("lib_4", "📖 Ajuda nos Estudos", "Jovens", "Me explique essa materia passo a passo de um jeito leve, com exemplo simples e uma pergunta no final:"),
        LibraryItem("lib_5", "💼 Orcamento e Cliente", "Trabalho", "Escreva uma mensagem educada e profissional para o cliente no WhatsApp ou me ajude a montar este orcamento:"),
        LibraryItem("lib_6", "🍲 Receita com o que Tem", "Casa", "Crie uma receita gostosa e barata usando apenas estes ingredientes que tenho em casa:"),
        LibraryItem("lib_s1", "🪨 Disciplina e Quebra de Vicio", "Mente Forte", "Me ajude a montar um plano pratico para vencer hoje um habito ruim ou vicio que atrasa minha vida: como cortar o gatilho antes da queda, vencer so as proximas 24 horas e substituir por acoes firmes:"),
        LibraryItem("lib_s2", "📖 Sabedoria de Proverbios e Salomao", "Sabedoria", "Explique 3 principios praticos de Proverbios e Eclesiastes (autocontrole, escolha de amizades, trabalho constante e guardar a lingua) aplicados a decisoes reais de hoje:"),
        LibraryItem("lib_s3", "🏛️ Marco Aurelio: Diario de Batalha Interna", "Sabedoria", "Mostre como Marco Aurelio usava o diario Meditacoes para vencer raiva, preguica e vaidade no dia a dia, e como aplicar isso hoje em 3 passos:"),
        LibraryItem("lib_s4", "⏳ Seneca: O Valor do Tempo", "Mente Forte", "Resuma de forma direta a licao de Seneca sobre parar de adiar mudancas reais e focar energia no que realmente constroi:"),
        LibraryItem("lib_s5", "🔥 Foco Total e Rotina de Reconstrucao", "Disciplina", "Monte comigo uma rotina simples e realista de manha, trabalho e noite para reorganizar minha mente, energia e foco sem exageros impossiveis:"),
        LibraryItem("lib_s6", "📜 Historia Real: Alexandria e Qumran", "Historia Antiga", "Compare com fatos documentados como os textos sobreviveram em Qumran (Mar Morto) versus o que se sabe de verdade sobre a Biblioteca de Alexandria:")
    )

    fun loadItems(context: Context): List<LibraryItem> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, null) ?: prefs.getString("items_json", null)
        if (raw.isNullOrBlank()) {
            val d = defaults()
            saveItems(context, d)
            return d
        }
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<LibraryItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(LibraryItem(o.optString("id", UUID.randomUUID().toString()), o.optString("title", "Sem titulo"), o.optString("category", "Geral"), o.optString("content", "")))
            }
            val merged = list.toMutableList()
            for (d in defaults()) {
                if (merged.none { it.id == d.id }) merged.add(d)
            }
            if (merged.isEmpty()) defaults() else merged
        }.getOrElse { defaults() }
    }

    fun saveItems(context: Context, items: List<LibraryItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("category", it.category).put("content", it.content))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).commit()
    }

    fun addItem(context: Context, title: String, category: String, content: String): List<LibraryItem> {
        val current = loadItems(context).toMutableList()
        current.add(0, LibraryItem(UUID.randomUUID().toString(), title.trim(), category.trim().ifBlank { "Mente Forte" }, content.trim()))
        saveItems(context, current)
        return current
    }

    fun deleteItem(context: Context, id: String): List<LibraryItem> {
        val updated = loadItems(context).filterNot { it.id == id }
        saveItems(context, updated)
        return updated
    }
}
