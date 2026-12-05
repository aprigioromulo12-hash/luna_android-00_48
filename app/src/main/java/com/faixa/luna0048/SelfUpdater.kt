package com.faixa.luna0048

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object SelfUpdater {
    private const val PREFS = "self_updater_prefs"

    fun getGhToken(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("gh_token", "") ?: ""

    fun saveGhToken(ctx: Context, token: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("gh_token", token.trim()).apply()
    }

    private fun openUrlFollow(rawUrl: String, ghToken: String = ""): HttpURLConnection {
        var url = rawUrl
        for (hop in 0..5) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 45000
                setRequestProperty("User-Agent", "AndroidApp-SelfUpdater")
                if (ghToken.isNotBlank() && url.contains("api.github.com")) {
                    setRequestProperty("Authorization", "Bearer $ghToken")
                }
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: break
                conn.disconnect()
                url = loc
            } else {
                return conn
            }
        }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 45000
        }
    }

    suspend fun fetchSourceCode(repoSlug: String, srcPath: String, ghToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openUrlFollow("https://api.github.com/repos/$repoSlug/contents/$srcPath", ghToken)
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()
            if (code !in 200..299) error("GitHub HTTP $code")
            val obj = JSONObject(body)
            val b64 = obj.getString("content").replace("\n", "")
            String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        repoSlug: String,
        apkAsset: String
    ): String = withContext(Dispatchers.IO) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            withContext(Dispatchers.Main) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
            return@withContext "Ative 'Permitir desta fonte' na tela que abriu e toque em Atualizar de novo."
        }
        val ghTok = getGhToken(context)
        var dlUrl = "https://github.com/$repoSlug/releases/download/latest/$apkAsset"
        var conn = openUrlFollow(dlUrl, ghTok)
        if (conn.responseCode !in 200..299 && ghTok.isNotBlank()) {
            conn.disconnect()
            val relConn = openUrlFollow("https://api.github.com/repos/$repoSlug/releases/tags/latest", ghTok)
            if (relConn.responseCode in 200..299) {
                val assets = JSONObject(relConn.inputStream.bufferedReader().use { it.readText() }).optJSONArray("assets")
                relConn.disconnect()
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name") == apkAsset) {
                            val apiAsset = a.getString("url")
                            val c2 = (URL(apiAsset).openConnection() as HttpURLConnection).apply {
                                instanceFollowRedirects = false
                                connectTimeout = 15000; readTimeout = 45000
                                setRequestProperty("Authorization", "Bearer $ghTok")
                                setRequestProperty("Accept", "application/octet-stream")
                            }
                            if (c2.responseCode in 301..308) {
                                val loc = c2.getHeaderField("Location")
                                c2.disconnect()
                                if (!loc.isNullOrBlank()) conn = openUrlFollow(loc)
                            } else conn = c2
                            break
                        }
                    }
                }
            } else relConn.disconnect()
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            return@withContext "Ainda sem release compilado ($code). Aguarde o GitHub concluir a build."
        }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val outFile = File(dir, apkAsset)
        conn.inputStream.use { input ->
            FileOutputStream(outFile).use { output -> input.copyTo(output) }
        }
        conn.disconnect()
        if (!outFile.exists() || outFile.length() < 500_000L) {
            return@withContext "Download incompleto (${outFile.length()} bytes)."
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        withContext(Dispatchers.Main) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
        "Instalador aberto (${outFile.length() / 1048576} MB). Toque em Atualizar!"
    }

    suspend fun aiEditAndPush(
        repoSlug: String,
        srcPath: String,
        ghToken: String,
        geminiKey: String,
        userRequest: String
    ): String = withContext(Dispatchers.IO) {
        if (ghToken.isBlank()) return@withContext "Cole seu Token GitHub (ghp_...) abaixo para autorizar o commit."
        if (geminiKey.isBlank()) return@withContext "Configure sua chave Gemini primeiro."
        if (userRequest.isBlank()) return@withContext "Escreva o que quer atualizar no codigo."

        val getConn = openUrlFollow("https://api.github.com/repos/$repoSlug/contents/$srcPath", ghToken)
        if (getConn.responseCode !in 200..299) {
            val c = getConn.responseCode; getConn.disconnect()
            return@withContext "Erro ao ler GitHub ($c)."
        }
        val fileJson = JSONObject(getConn.inputStream.bufferedReader().use { it.readText() })
        getConn.disconnect()
        val sha = fileJson.getString("sha")
        val oldCode = String(Base64.decode(fileJson.getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)

        val prompt = """
            Voce e engenheiro Kotlin Android. Aplique apenas a mudanca pedida no arquivo $srcPath.
            Responda SOMENTE JSON valido sem markdown: {"search":"trecho exato antigo","replace":"novo trecho","summary":"resumo curto"}
            Pedido: $userRequest

            Codigo atual (trecho):
            ${oldCode.take(26000)}
        """.trimIndent()

        val gUrl = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent?key=$geminiKey"
        val gConn = (URL(gUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("temperature", 0.1).put("responseMimeType", "application/json"))
        gConn.outputStream.bufferedWriter().use { it.write(body.toString()) }
        if (gConn.responseCode !in 200..299) {
            val c = gConn.responseCode; gConn.disconnect()
            return@withContext "Erro Gemini ($c)."
        }
        val gResp = JSONObject(gConn.inputStream.bufferedReader().use { it.readText() })
        gConn.disconnect()
        val rawOut = gResp.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
        val patch = JSONObject(rawOut.removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
        val search = patch.getString("search")
        val replace = patch.getString("replace")
        val summary = patch.optString("summary", "Auto-update via app")
        if (search.isBlank() || !oldCode.contains(search)) {
            return@withContext "IA nao encontrou trecho exato seguro para editar."
        }
        val newCode = oldCode.replaceFirst(search, replace)
        val newB64 = Base64.encodeToString(newCode.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        val putConn = (URL("https://api.github.com/repos/$repoSlug/contents/$srcPath").openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            connectTimeout = 15000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $ghToken")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        val putBody = JSONObject()
            .put("message", "AutoUpdate: $summary")
            .put("content", newB64)
            .put("sha", sha)
        putConn.outputStream.bufferedWriter().use { it.write(putBody.toString()) }
        val pCode = putConn.responseCode
        putConn.disconnect()
        if (pCode !in 200..299) return@withContext "Falha no push GitHub ($pCode)."
        "Push enviado ($summary)! Aguarde ~2 min pro GitHub compilar e toque em Baixar e Instalar."
    }
}

@Composable
fun SelfUpdateDialog(
    repoSlug: String,
    apkAsset: String,
    srcPath: String,
    geminiKey: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ghToken by remember { mutableStateOf(SelfUpdater.getGhToken(context)) }
    var editReq by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("Pronto. Baixe a ultima build do GitHub ou leia seu codigo.") }
    var codePreview by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Color(0xFF0A111A),
        title = {
            Text("Auto-Atualizacao ($repoSlug)", color = Color(0xFFFFA826), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(statusMsg, color = Color(0xFF45C4FF), fontSize = 12.sp)
                if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            statusMsg = "Baixando APK mais recente..."
                            statusMsg = SelfUpdater.downloadAndInstallApk(context, repoSlug, apkAsset)
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Baixar e Instalar Ultimo APK")
                }

                OutlinedButton(
                    onClick = {
                        scope.launch {
                            busy = true
                            statusMsg = "Lendo $srcPath no GitHub..."
                            val r = SelfUpdater.fetchSourceCode(repoSlug, srcPath, ghToken)
                            if (r.isSuccess) {
                                val code = r.getOrThrow()
                                statusMsg = "Codigo lido: ${code.lines().size} linhas."
                                codePreview = code.take(3500)
                            } else {
                                statusMsg = "Erro: ${r.exceptionOrNull()?.message}"
                            }
                            busy = false
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Ler Proprio Codigo (GitHub)")
                }

                OutlinedTextField(
                    value = ghToken,
                    onValueChange = {
                        ghToken = it
                        SelfUpdater.saveGhToken(context, it)
                    },
                    label = { Text("Token GitHub (opcional p/ editar codigo)", fontSize = 11.sp) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = editReq,
                    onValueChange = { editReq = it },
                    label = { Text("Pedido de melhoria no codigo", fontSize = 11.sp) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            statusMsg = "IA editando e enviando pro GitHub..."
                            statusMsg = SelfUpdater.aiEditAndPush(repoSlug, srcPath, ghToken, geminiKey, editReq)
                            busy = false
                        }
                    },
                    enabled = !busy && editReq.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Aplicar Mudanca e Compilar na Nuvem")
                }

                if (codePreview.isNotBlank()) {
                    Text(
                        text = codePreview,
                        color = Color(0xFFD8E4F0),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("Fechar", color = Color(0xFFFFA826))
            }
        }
    )
}
