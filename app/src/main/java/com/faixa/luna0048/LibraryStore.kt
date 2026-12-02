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
    private const val KEY = "items_json"

    private fun defaults(): List<LibraryItem> = listOf(
        LibraryItem(
            id = "lib_1",
            title = "🕊️ Responder sem Briga",
            category = "Familia",
            content = "Me ajude a responder essa mensagem com calma, respeito e sem briga, mantendo a paz na familia:"
        ),
        LibraryItem(
            id = "lib_2",
            title = "🤝 Acalmar e Resolver",
            category = "Familia",
            content = "Teve uma discussao aqui em casa. Me ajude a enxergar os dois lados com calma e achar uma saida de paz:"
        ),
        LibraryItem(
            id = "lib_3",
            title = "👴 Explicar Bem Simples",
            category = "Facil",
            content = "Explique isso com palavras bem faceis, letras claras e passos bem curtos para qualquer pessoa entender:"
        ),
        LibraryItem(
            id = "lib_4",
            title = "📖 Ajuda nos Estudos",
            category = "Jovens",
            content = "Me explique essa materia passo a passo de um jeito leve, com exemplo simples e uma pergunta no final:"
        ),
        LibraryItem(
            id = "lib_5",
            title = "💼 Orcamento e Cliente",
            category = "Trabalho",
            content = "Escreva uma mensagem educada e profissional para o cliente no WhatsApp ou me ajude a montar este orcamento:"
        ),
        LibraryItem(
            id = "lib_6",
            title = "🍲 Receita com o que Tem",
            category = "Casa",
            content = "Crie uma receita gostosa e barata usando apenas estes ingredientes que tenho em casa:"
        )
    )

    fun loadItems(context: Context): List<LibraryItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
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
                list.add(
                    LibraryItem(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", "Sem titulo"),
                        category = o.optString("category", "Geral"),
                        content = o.optString("content", "")
                    )
                )
            }
            if (list.isEmpty()) defaults() else list
        }.getOrElse { defaults() }
    }

    fun saveItems(context: Context, items: List<LibraryItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("category", it.category)
                    .put("content", it.content)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, arr.toString())
            .apply()
    }

    fun addItem(context: Context, title: String, category: String, content: String): List<LibraryItem> {
        val current = loadItems(context).toMutableList()
        current.add(
            0,
            LibraryItem(
                id = UUID.randomUUID().toString(),
                title = title.trim(),
                category = category.trim().ifBlank { "Familia" },
                content = content.trim()
            )
        )
        saveItems(context, current)
        return current
    }

    fun deleteItem(context: Context, id: String): List<LibraryItem> {
        val updated = loadItems(context).filterNot { it.id == id }
        saveItems(context, updated)
        return updated
    }
}
