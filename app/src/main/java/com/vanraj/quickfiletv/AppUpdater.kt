package com.vanraj.quickfiletv

import android.content.Context
import android.content.Intent
import android.os.Environment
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

    suspend fun checkAndUpdate(context: Context) {
        withContext(Dispatchers.Main) {
            Toast.makeText(context, "અપડેટ ચેક થઈ રહ્યું છે...", Toast.LENGTH_SHORT).show()
        }
        val result = withContext(Dispatchers.IO) {
            try {
                val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                val currentVer = pInfo.versionName ?: "1.0.0"

                val conn = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github.v3+json")
                conn.connectTimeout = 6000
                conn.readTimeout = 8000

                if (conn.responseCode != 200) return@withContext "કોઈ નવું અપડેટ મળ્યું નથી (v$currentVer)"

                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val tag = json.optString("tag_name", "").removePrefix("v")
                if (tag.isEmpty() || tag == currentVer) {
                    return@withContext "એપ અપ-ટુ-ડેટ છે (v$currentVer)"
                }

                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val targetKey = if (BuildConfig.IS_TV_APP) "TV" else "Phone"
                        if (a.optString("name").contains(targetKey, ignoreCase = true) && a.optString("name").endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url")
                            break
                        }
                    }
                }
                if (apkUrl == null) return@withContext "નવું વર્ઝન v$tag છે, પણ APK ફાઈલ નથી"

                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "નવું વર્ઝન v$tag ડાઉનલોડ થઈ રહ્યું છે...", Toast.LENGTH_LONG).show()
                }

                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                val apkFile = File(dir, "QuickFileTV-update.apk")
                URL(apkUrl).openStream().use { input ->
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
