package com.tessytv.android.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.tessytv.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Ultima versione pubblicata su GitHub Releases. */
data class UpdateInfo(val version: String, val notes: String, val apkUrl: String, val size: Long)

/**
 * Aggiornamenti dall'ultima Release della repo GitHub:
 * controlla la versione, scarica l'APK e apre l'installatore di Android.
 */
object Updater {
    private const val API_URL = "https://api.github.com/repos/xT3SSY/TessyTV-Android/releases/latest"

    val installedVersion: String get() = BuildConfig.VERSION_NAME

    private fun parts(v: String): List<Int> =
        v.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }

    fun isNewer(remote: String, local: String = installedVersion): Boolean {
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** null se non ci sono Release o non si riesce a contattare GitHub. */
    suspend fun checkLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "TessyTV-Android")
            }
            if (conn.responseCode != 200) return@runCatching null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            conn.disconnect()
            val assets = json.optJSONArray("assets") ?: return@runCatching null
            var apk: JSONObject? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").lowercase().endsWith(".apk")) { apk = a; break }
            }
            apk ?: return@runCatching null
            UpdateInfo(
                version = json.optString("tag_name").removePrefix("v"),
                notes = json.optString("body").trim(),
                apkUrl = apk.getString("browser_download_url"),
                size = apk.optLong("size")
            )
        }.getOrNull()
    }

    private fun updatesDir(context: Context) = File(context.cacheDir, "updates").apply { mkdirs() }

    /** Scarica l'APK nella cache dell'app, con avanzamento 0..1. */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = updatesDir(context)
            dir.listFiles()?.forEach { it.delete() }
            val target = File(dir, "TessyTV-${info.version}.apk")
            val part = File(dir, target.name + ".part")
            val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "TessyTV-Android")
            }
            if (conn.responseCode !in 200..299) throw IllegalStateException("Errore HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            conn.disconnect()
            if (info.size > 0 && part.length() != info.size) {
                part.delete()
                throw IllegalStateException("Download incompleto")
            }
            part.renameTo(target)
            target
        }

    /** Android 8+: l'utente deve consentire a TessyTV di installare app (una volta sola). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Apre l'installatore di sistema sull'APK scaricato. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
