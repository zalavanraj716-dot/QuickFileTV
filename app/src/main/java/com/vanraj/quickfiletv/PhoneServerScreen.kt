package com.vanraj.quickfiletv

import android.Manifest
import android.content.Intent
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
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.launch

@Composable
fun PhoneServerScreen(onSwitchToTv: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    fun checkStoragePerm(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    var hasStoragePerm by remember { mutableStateOf(checkStoragePerm()) }
    var phoneIp by remember { mutableStateOf(NetworkUtils.getLocalIpAddress()) }

    fun ensureServerStarted() {
        ServerHolder.start(8080)
        try {
            val svcIntent = Intent(context, FileServerService::class.java)
            ContextCompat.startForegroundService(context, svcIntent)
        } catch (_: Exception) {}
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                phoneIp = NetworkUtils.getLocalIpAddress()
                hasStoragePerm = checkStoragePerm()
                if (hasStoragePerm) ensureServerStarted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val multiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasStoragePerm = checkStoragePerm()
        if (hasStoragePerm) ensureServerStarted()
    }

    LaunchedEffect(Unit) {
        val permsToAsk = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permsToAsk.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            permsToAsk.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            permsToAsk.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (permsToAsk.isNotEmpty()) multiPermLauncher.launch(permsToAsk.toTypedArray())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            Toast.makeText(context, "ફાઈલો બતાવવા માટે 'All files access' ચાલુ કરો", Toast.LENGTH_LONG).show()
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
        } else {
            ensureServerStarted()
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
            Text("Auto-Connect File Server", color = Color(0xFF8B949E), fontSize = 15.sp)

            Spacer(Modifier.height(28.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF181D27))
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (hasStoragePerm) "સર્વર: ✅ ચાલુ છે (ઓટો-કનેક્ટ)" else "સર્વર: ❌ પરમિશન બાકી",
                        color = if (hasStoragePerm) Color(0xFF6CE5B1) else Color(0xFFFF6B6B),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text("IP: $phoneIp:8080", color = Color(0xFFB0BAC9), fontSize = 14.sp)
                    Text(
                        "હવે ફોનનું Hotspot ચાલુ રાખીને સીધી TV ની એપ ખોલો — કોઈ સ્કેન કરવાની જરૂર નથી.",
                        color = Color.White,
                        fontSize = 14.sp
                    )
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
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935))
                ) {
                    Text("All Files Access પરમિશન આપો")
                }
            }
        }
    }
}
