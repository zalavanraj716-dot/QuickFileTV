package com.vanraj.quickfiletv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object AppUpdater {
    private const val REPO = "zalavanraj716-dot/QuickFileTV"

    private fun openWithRedirects(urlStr: String): HttpURLConnection {
        var currentUrl = urlStr
        repeat(5) {
            val conn = URL(currentUrl).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "QuickFileTV-Updater")
            conn.setRequestProperty("Accept", "application/vnd.github.v3+json")
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: return conn
                conn.disconnect()
                currentUrl = loc
            } else {
                return conn
            }
        }
        throw Exception("Too many redirects")
    }

    suspend fun checkAndUpdate(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "પહેલા 'Install unknown apps' પરમિશન ચાલુ કરો", Toast.LENGTH_LONG).show()
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
            return
        }

        withContext(Dispatchers.Main) {
            Toast.makeText(context, "અપડેટ ચેક થઈ રહ્યું છે...", Toast.LENGTH_SHORT).show()
        }

        val result = withContext(Dispatchers.IO) {
            try {
                val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                val currentVer = pInfo.versionName ?: "1.0.0"

                val conn = openWithRedirects("https://api.github.com/repos/$REPO/releases/latest")
                if (conn.responseCode != 200) {
                    return@withContext "અપડેટ ચેક ફેલ (HTTP ${conn.responseCode})"
                }

                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val tag = json.optString("tag_name", "").removePrefix("v")
                if (tag.isEmpty() || tag == currentVer) {
                    return@withContext "એપ અપ-ટુ-ડેટ છે (v$currentVer)"
                }

                val targetKey = if (BuildConfig.IS_TV_APP) "TV" else "Phone"
                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name")
                        if (name.contains(targetKey, ignoreCase = true) && name.endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url")
                            break
                        }
                    }
                }
                if (apkUrl == null) return@withContext "નવું વર્ઝન v$tag છે, પણ $targetKey APK નથી"

                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "v$tag ડાઉનલોડ થઈ રહ્યું છે...", Toast.LENGTH_LONG).show()
                }

                val dlConn = openWithRedirects(apkUrl)
                if (dlConn.responseCode != 200) {
                    return@withContext "ડાઉનલોડ ફેલ (HTTP ${dlConn.responseCode})"
                }

                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                dir?.mkdirs()
                val apkFile = File(dir, "QuickFile-$targetKey-update.apk")
                dlConn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output -> input.copyTo(output) }
                }

                withContext(Dispatchers.Main) {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apkFile)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
                null
            } catch (e: Exception) {
                "અપડેટ એરર: ${e.message}"
            }
        }
        if (result != null) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, result, Toast.LENGTH_LONG).show()
            }
        }
    }
}
