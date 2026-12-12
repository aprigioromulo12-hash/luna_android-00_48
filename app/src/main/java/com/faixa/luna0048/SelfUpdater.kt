package com.faixa.luna0048

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
        (ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("gh_token", "") ?: "").replace(Regex("\\s+"), "")

    fun saveGhToken(ctx: Context, token: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("gh_token", token.replace(Regex("\\s+"), "")).apply()
    }

    private fun openUrlFollow(rawUrl: String, ghToken: String = "", accept: String = ""): HttpURLConnection {
        var url = rawUrl
        for (hop in 0..5) {
            val isApi = url.contains("api.github.com")
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 45000
                setRequestProperty("User-Agent", "AndroidApp-SelfUpdater")
                if (isApi && ghToken.isNotBlank()) setRequestProperty("Authorization", "Bearer ${ghToken.trim()}")
                if (isApi && accept.isNotBlank()) setRequestProperty("Accept", accept)
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: break
                conn.disconnect()
                url = loc
            } else return conn
        }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000; readTimeout = 45000
            setRequestProperty("User-Agent", "AndroidApp-SelfUpdater")
        }
    }

    private fun discoverModels(cleanGem: String): List<String> {
        val list = mutableListOf<String>()
        runCatching {
            val c = (URL("https://generativelanguage.googleapis.com/v1beta/models?key=$cleanGem").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000; readTimeout = 10000
            }
            if (c.responseCode in 200..299) {
                val arr = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("models")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val m = arr.getJSONObject(i)
                        val name = m.optString("name").removePrefix("models/")
                        val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                        if (methods.contains("generateContent") && name.startsWith("gemini-")
                            && !name.contains("embedding") && !name.contains("imagen")
                            && !name.contains("tts") && !name.contains("vision")
                        ) list.add(name)
                    }
                }
            }
            c.disconnect()
        }
        val pref = listOf("gemini-3.8-flash", "gemini-4-hydrogen", "gemini-2.5-flash", "gemini-3.5-flash-lite")
        return (pref.filter { it in list } + list.filter { it !in pref } + pref).distinct()
    }

    suspend fun fetchSourceCode(repoSlug: String, srcPath: String, ghToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = openUrlFollow("https://api.github.com/repos/$repoSlug/contents/$srcPath", ghToken.trim())
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()
            if (code == 404) error("GitHub 404: token sem acesso a este repositorio privado ou arquivo nao encontrado")
            if (code == 401 || code == 403) error("GitHub $code: token invalido, vencido ou sem permissao Contents")
            if (code !in 200..299) error("GitHub HTTP $code")
            val b64 = JSONObject(body).getString("content").replace("\n", "")
            String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
        }
    }

    suspend fun downloadAndInstallApk(context: Context, repoSlug: String, apkAsset: String): String = withContext(Dispatchers.IO) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            withContext(Dispatchers.Main) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return@withContext "Ative 'Permitir desta fonte' e toque em Atualizar de novo."
        }
        val ghTok = getGhToken(context).trim()
        if (ghTok.isBlank()) {
            return@withContext "Repositorio privado: cole o Token GitHub na ponte primeiro."
        }
        var conn: HttpURLConnection? = null
        var lastCode = 0
        var assetDate = ""
        for (ep in listOf("https://api.github.com/repos/$repoSlug/releases/tags/latest", "https://api.github.com/repos/$repoSlug/releases/latest")) {
            val rc = openUrlFollow(ep, ghTok)
            lastCode = rc.responseCode
            if (lastCode in 200..299) {
                val assets = JSONObject(rc.inputStream.bufferedReader().use { it.readText() }).optJSONArray("assets")
                rc.disconnect()
                if (assets != null && assets.length() > 0) {
                    var u = ""
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val n = a.optString("name")
                        if (n == apkAsset || (u.isBlank() && n.endsWith(".apk"))) {
                            u = a.getString("url")
                            assetDate = a.optString("updated_at")
                            if (n == apkAsset) break
                        }
                    }
                    if (u.isNotBlank()) { conn = openUrlFollow(u, ghTok, "application/octet-stream"); break }
                    return@withContext "Release latest existe, mas sem o arquivo $apkAsset."
                }
                return@withContext "Release latest existe, mas esta sem APK anexado."
            } else rc.disconnect()
        }
        if (conn == null) {
            return@withContext when (lastCode) {
                401, 403 -> "GitHub $lastCode: token invalido, vencido ou sem permissao Contents neste repositorio."
                404 -> "GitHub 404: Release latest nao encontrada para este token/repositorio."
                else -> "Falha ao consultar a Release no GitHub ($lastCode)."
            }
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            return@withContext "Falha ao baixar o APK da Release ($code)."
        }
        val outFile = File(File(context.cacheDir, "updates").apply { mkdirs() }, apkAsset)
        if (outFile.exists()) outFile.delete()
        conn.inputStream.use { inp -> FileOutputStream(outFile).use { out -> inp.copyTo(out) } }
        conn.disconnect()
        if (!outFile.exists() || outFile.length() < 500_000L) return@withContext "Download incompleto (${outFile.length()} bytes)."
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        withContext(Dispatchers.Main) {
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        "Instalador aberto (${outFile.length() / 1048576} MB, APK de $assetDate). Toque em Atualizar!"
    }

    suspend fun aiEditAndPush(repoSlug: String, srcPath: String, ghToken: String, geminiKey: String, userRequest: String): String = withContext(Dispatchers.IO) {
        val cleanGh = ghToken.trim()
        val cleanGem = geminiKey.replace(Regex("\\s+"), "")
        if (cleanGh.isBlank()) return@withContext "Cole seu Token GitHub (ghp_...) abaixo para autorizar o commit."
        if (cleanGem.isBlank()) return@withContext "Configure sua chave Gemini primeiro."
        if (userRequest.isBlank()) return@withContext "Escreva o que quer atualizar no codigo."

        val getConn = openUrlFollow("https://api.github.com/repos/$repoSlug/contents/$srcPath", cleanGh)
        val gCode = getConn.responseCode
        if (gCode !in 200..299) { getConn.disconnect(); return@withContext if (gCode == 404) "Erro ao ler GitHub (404): token sem acesso a este repositorio privado." else if (gCode == 401 || gCode == 403) "Erro ao ler GitHub ($gCode): token invalido, vencido ou sem permissao Contents." else "Erro ao ler GitHub ($gCode)." }
        val fileJson = JSONObject(getConn.inputStream.bufferedReader().use { it.readText() })
        getConn.disconnect()
        val sha = fileJson.getString("sha")
        val oldCode = String(Base64.decode(fileJson.getString("content").replace("\n", ""), Base64.DEFAULT), Charsets.UTF_8)

        val prompt = """
            Voce e engenheiro Kotlin Android. Aplique apenas a mudanca pedida no arquivo $srcPath.
            Responda SOMENTE JSON valido sem markdown: {"search":"trecho exato antigo","replace":"novo trecho","summary":"resumo curto"}
            Pedido: $userRequest

            Codigo atual:
            ${oldCode.take(60000)}
        """.trimIndent()

        var rawOut = ""
        var lastErr = 0
        for (model in discoverModels(cleanGem)) {
            val gConn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$cleanGem").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 15000; readTimeout = 45000; doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                .put("generationConfig", JSONObject().put("temperature", 0.1).put("responseMimeType", "application/json"))
            gConn.outputStream.bufferedWriter().use { it.write(body.toString()) }
            val rc = gConn.responseCode
            if (rc in 200..299) {
                rawOut = JSONObject(gConn.inputStream.bufferedReader().use { it.readText() })
                    .getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                    .getJSONArray("parts").getJSONObject(0).getString("text").trim()
                gConn.disconnect()
                if (rawOut.isNotBlank()) break
            } else { lastErr = rc; gConn.disconnect() }
        }
        if (rawOut.isBlank()) return@withContext "Erro Gemini ($lastErr)."

        val patch = runCatching { JSONObject(rawOut.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()) }
            .getOrElse { return@withContext "IA retornou JSON invalido." }
        val search = patch.optString("search", "")
        val replace = patch.optString("replace", "")
        val summary = patch.optString("summary", "Auto-update via app")
        if (search.isBlank() || !oldCode.contains(search)) return@withContext "IA nao encontrou trecho exato seguro para editar."
        val newCode = oldCode.replaceFirst(search, replace)
        if (newCode.lines().size < 20 || newCode.length < (oldCode.length * 0.55).toInt()) return@withContext "Bloqueado por seguranca: alteracao reduziria demais o arquivo."

        val putConn = (URL("https://api.github.com/repos/$repoSlug/contents/$srcPath").openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"; connectTimeout = 15000; readTimeout = 30000; doOutput = true
            setRequestProperty("User-Agent", "AndroidApp-SelfUpdater")
            setRequestProperty("Authorization", "Bearer $cleanGh")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        putConn.outputStream.bufferedWriter().use {
            it.write(JSONObject().put("message", "AutoUpdate: $summary").put("content", Base64.encodeToString(newCode.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)).put("sha", sha).toString())
        }
        val pCode = putConn.responseCode
        putConn.disconnect()
        if (pCode !in 200..299) return@withContext if (pCode == 401 || pCode == 403 || pCode == 404) "Falha no push GitHub ($pCode): token sem permissao Contents de escrita neste repositorio." else "Falha no push GitHub ($pCode)."
        "Push enviado ($summary)! Aguarde ~2 min e toque em Baixar e Instalar."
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
    val pkgInfo = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    val realVersionName = pkgInfo.versionName ?: "?"
    val realVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        pkgInfo.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        pkgInfo.versionCode.toLong()
    }
    var selectedPath by remember { mutableStateOf(srcPath) }
    val targetFiles = remember(srcPath) {
        listOf(
            srcPath to "Brain",
            "app/src/main/java/com/faixa/luna0048/MainActivity.kt" to "Main",
            "app/src/main/java/com/faixa/luna0048/SelfUpdater.kt" to "Updater",
            "app/build.gradle.kts" to "Gradle"
        )
    }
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
                Text(
                    "Versao instalada real: v$realVersionName (code $realVersionCode)",
                    color = Color(0xFFD8E4F0),
                    fontSize = 11.sp
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    targetFiles.forEach { (path, label) ->
                        OutlinedButton(
                            onClick = { selectedPath = path },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Text(
                                label,
                                fontSize = 10.sp,
                                color = if (selectedPath == path) Color(0xFFFFA826) else Color(0xFFD8E4F0)
                            )
                        }
                    }
                }
                Text("Alvo: $selectedPath", color = Color(0xFF8AA4C0), fontSize = 10.sp)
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
                            statusMsg = "Lendo $selectedPath no GitHub..."
                            val r = SelfUpdater.fetchSourceCode(repoSlug, selectedPath, ghToken)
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
                    Text("Ler Codigo Selecionado (GitHub)")
                }

                OutlinedTextField(
                    value = ghToken,
                    onValueChange = {
                        ghToken = it
                        SelfUpdater.saveGhToken(context, it)
                    },
                    label = { Text("Token GitHub (obrigatorio: repo privado)", fontSize = 11.sp) },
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
                            statusMsg = "IA editando $selectedPath..."
                            statusMsg = SelfUpdater.aiEditAndPush(repoSlug, selectedPath, ghToken, geminiKey, editReq)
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
