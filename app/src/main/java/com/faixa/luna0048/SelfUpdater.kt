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
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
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
    private const val PREFS = "self_updater_secure_prefs"
    private const val LEGACY_PREFS = "self_updater_prefs"

    private fun securePrefs(ctx: Context) = run {
        val masterKey = MasterKey.Builder(ctx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            ctx,
            PREFS,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun getGhToken(ctx: Context): String {
        val secure = securePrefs(ctx)
        val token = secure.getString("gh_token", "").orEmpty()
        if (token.isNotBlank()) return token.replace(Regex("\\s+"), "")

        val legacy = ctx.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val legacyToken = legacy.getString("gh_token", "").orEmpty()
        if (legacyToken.isNotBlank()) {
            secure.edit().putString("gh_token", legacyToken.replace(Regex("\\s+"), "")).apply()
            legacy.edit().remove("gh_token").apply()
        }
        return legacyToken.replace(Regex("\\s+"), "")
    }

    fun saveGhToken(ctx: Context, token: String) {
        securePrefs(ctx).edit()
            .putString("gh_token", token.replace(Regex("\\s+"), "")).apply()
        ctx.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE).edit()
            .remove("gh_token").apply()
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
        val pref = listOf("gemini-3.8-flash-lite", "gemini-3.8-flash", "gemini-3.1-flash-lite", "gemini-3.1-flash")
        return pref.filter { it in list }.ifEmpty { list.take(3).ifEmpty { pref } }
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

}

@Composable
fun SelfUpdateDialog(
    repoSlug: String,
    apkAsset: String,
    srcPath: String,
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
                            try {
                                statusMsg = "Baixando APK mais recente..."
                                statusMsg = SelfUpdater.downloadAndInstallApk(context, repoSlug, apkAsset)
                            } catch (e: Exception) {
                                statusMsg = "Falha na conexão ou na atualização: ${e.message ?: "erro inesperado"}"
                            } finally {
                                busy = false
                            }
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
                            try {
                                statusMsg = "Lendo $selectedPath no GitHub..."
                                val r = SelfUpdater.fetchSourceCode(repoSlug, selectedPath, ghToken)
                                if (r.isSuccess) {
                                    val code = r.getOrThrow()
                                    statusMsg = "Codigo lido: ${code.lines().size} linhas."
                                    codePreview = code.take(3500)
                                } else {
                                    statusMsg = "Erro: ${r.exceptionOrNull()?.message}"
                                }
                            } catch (e: Exception) {
                                statusMsg = "Falha na conexão com GitHub: ${e.message ?: "erro inesperado"}"
                            } finally {
                                busy = false
                            }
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
