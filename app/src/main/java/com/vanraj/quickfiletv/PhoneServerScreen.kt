package com.vanraj.quickfiletv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun PhoneServerScreen(onSwitchToTv: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasStoragePerm by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true
        )
    }
    var statusText by remember { mutableStateOf("સર્વર ચાલુ છે. TV નો QR કોડ સ્કેન કરો.") }
    val phoneIp = remember { NetworkUtils.getLocalIpAddress() }
    LaunchedEffect(hasStoragePerm) {
        if (hasStoragePerm) {
            val svcIntent = Intent(context, FileServerService::class.java)
            ContextCompat.startForegroundService(context, svcIntent)
        }
    }

    val storagePermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasStoragePerm = true
    }

    val qrLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val content = result.contents
        if (content != null && content.startsWith("quickfiletv://")) {
            val tvHost = content.removePrefix("quickfiletv://")
            statusText = "TV ($tvHost) સાથે કનેક્ટ થઈ રહ્યું છે..."
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        val myIp = NetworkUtils.getLocalIpAddress()
                        val url = URL("http://$tvHost/pair?ip=$myIp&port=8080")
                        val conn = url.openConnection() as HttpURLConnection
                        conn.connectTimeout = 5000
                        conn.responseCode == 200
                    } catch (e: Exception) {
                        false
                    }
                }
                statusText = if (ok) {
                    "✅ TV સાથે કનેક્ટ થઈ ગયું! હવે TV રિમોટથી ફાઈલો જુઓ."
                } else {
                    "❌ કનેક્ટ ના થયું. ચેક કરો કે ફોન અને TV એક જ Wi-Fi/Hotspot પર છે."
                }
            }
        } else if (content != null) {
            Toast.makeText(context, "આ QuickFile TV નો QR કોડ નથી", Toast.LENGTH_SHORT).show()
        }
    }

    fun launchQrScanner() {
        val options = ScanOptions().apply {
            setCaptureActivity(PortraitCaptureActivity::class.java)
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("TV નો QR કોડ બોક્સમાં રાખો")
            setCameraId(0)
            setBeepEnabled(true)
            setBarcodeImageEnabled(false)
            setOrientationLocked(true)
        }
        qrLauncher.launch(options)
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            launchQrScanner()
        } else {
            Toast.makeText(context, "QR સ્કેન કરવા માટે કેમેરા પરમિશન જરૂરી છે", Toast.LENGTH_LONG).show()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0E1117))) {
        IconButton(
            onClick = { scope.launch { AppUpdater.checkAndUpdate(context) } },
            modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
        ) {
            Icon(Icons.Default.SystemUpdate, contentDescription = "Update", tint = Color(0xFF4DA3FF))
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("QuickFile Phone", color = Color(0xFF4DA3FF), fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Mobile File Server", color = Color(0xFF8B949E), fontSize = 15.sp)

            Spacer(Modifier.height(28.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27))
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ફોન IP: $phoneIp:8080", color = Color(0xFF6CE5B1), fontWeight = FontWeight.Medium)
                    Text(statusText, color = Color.White, fontSize = 15.sp)
                }
            }

            Spacer(Modifier.height(24.dp))

            if (!hasStoragePerm) {
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        } else {
                            storagePermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("All Files Access પરમિશન આપો")
                }
                Spacer(Modifier.height(12.dp))
            }

            Button(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        hasStoragePerm = Environment.isExternalStorageManager()
                    }
                    val camGranted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (camGranted) {
                        launchQrScanner()
                    } else {
                        cameraPermLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                modifier = Modifier.fillMaxWidth().height(58.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1A73E8))
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text("TV નો QR કોડ સ્કેન કરો", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
