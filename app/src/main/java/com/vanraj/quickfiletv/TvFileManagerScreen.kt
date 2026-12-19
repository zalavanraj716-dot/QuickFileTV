package com.vanraj.quickfiletv

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import android.os.Environment
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

@Composable
fun TvFileManagerScreen(onSwitchToPhone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var phoneIp by remember { mutableStateOf<String?>(null) }
    var phonePort by remember { mutableStateOf(8080) }
    val tvIp = remember { NetworkUtils.getLocalIpAddress() }
    val qrBitmap = remember(tvIp) { NetworkUtils.generateQrBitmap("quickfiletv://$tvIp:8081", 512) }

    fun notifyPhoneDisconnect(ip: String?, port: Int) {
        if (ip.isNullOrEmpty()) return
        Thread {
            try {
                val conn = URL("http://$ip:$port/disconnect").openConnection() as HttpURLConnection
                conn.connectTimeout = 2000
                conn.responseCode
            } catch (_: Exception) {}
        }.start()
    }

    DisposableEffect(phoneIp, phonePort) {
        onDispose {
            notifyPhoneDisconnect(phoneIp, phonePort)
        }
    }

    // Start TV Pair Server
    DisposableEffect(Unit) {
        val pairServer = TvPairServer(8081) { ip, port ->
            phoneIp = ip
            phonePort = port
        }
        pairServer.start()
        onDispose { pairServer.stop() }
    }

    if (phoneIp == null) {
        // QR Code Pairing Screen
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0E1117)),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.align(Alignment.TopEnd).padding(20.dp)) {
                TvActionButton(
                    text = "Update",
                    icon = Icons.Default.SystemUpdate,
                    onClick = { scope.launch { AppUpdater.checkAndUpdate(context) } }
                )
            }
            Row(
                modifier = Modifier.padding(32.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(40.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(260.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "TV QR Code",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "QuickFileTV",
                        color = Color(0xFF4DA3FF),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "ફોનની QuickFileTV એપથી આ QR કોડ સ્કેન કરો",
                        color = Color.White,
                        fontSize = 20.sp
                    )
                    Text(
                        "બંને ડિવાઇસ એક જ Wi-Fi અથવા ફોનના Hotspot પર હોવા જોઈએ.",
                        color = Color(0xFF9AA4B2),
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "TV IP: $tvIp:8081",
                        color = Color(0xFF6CE5B1),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(12.dp))
                    TvActionButton(
                        text = "Phone Mode માં જાઓ",
                        icon = Icons.Default.Smartphone,
                        onClick = onSwitchToPhone
                    )
                }
            }
        }
        return
    }

    // Connected: Samsung My Files Style Manager
    var currentPath by remember { mutableStateOf("") }
    var fileList by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("quickfile_tv_prefs", android.content.Context.MODE_PRIVATE) }
    var sortField by remember {
        val saved = prefs.getString("sort_field", SortField.DATE.name)
        mutableStateOf(runCatching { SortField.valueOf(saved ?: SortField.DATE.name) }.getOrDefault(SortField.DATE))
    }
    var isAscending by remember {
        mutableStateOf(prefs.getBoolean("is_ascending", false))
    }
    var viewMode by remember {
        val saved = prefs.getString("view_mode", ViewMode.MEDIUM_GRID.name)
        mutableStateOf(runCatching { ViewMode.valueOf(saved ?: ViewMode.MEDIUM_GRID.name) }.getOrDefault(ViewMode.MEDIUM_GRID))
    }

    LaunchedEffect(sortField, isAscending, viewMode) {
        prefs.edit()
            .putString("sort_field", sortField.name)
            .putBoolean("is_ascending", isAscending)
            .putString("view_mode", viewMode.name)
            .apply()
    }
    var selectedFile by remember { mutableStateOf<FileItem?>(null) }
    var previewImageUrl by remember { mutableStateOf<String?>(null) }
    var previewVideoUrl by remember { mutableStateOf<String?>(null) }

    fun loadFiles(path: String) {
        isLoading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val enc = URLEncoder.encode(path, "UTF-8")
                    val url = URL("http://$phoneIp:$phonePort/list?path=$enc")
                    val conn = url.openConnection() as HttpURLConnection
                    conn.connectTimeout = 5000
                    conn.readTimeout = 8000
                    val text = conn.inputStream.bufferedReader().readText()
                    val arr = JSONArray(text)
                    val list = mutableListOf<FileItem>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        list.add(
                            FileItem(
                                name = o.getString("name"),
                                path = o.getString("path"),
                                isDir = o.getBoolean("isDir"),
                                size = o.getLong("size"),
                                lastModified = o.getLong("lastModified")
                            )
                        )
                    }
                    list
                } catch (e: Exception) {
                    null
                }
            }
            if (result != null) {
                fileList = result
            } else {
                Toast.makeText(context, "કનેક્શન એરર ($phoneIp:$phonePort). ફોનમાં All Files પરમિશન ચેક કરો.", Toast.LENGTH_LONG).show()
            }
            isLoading = false
        }
    }

    LaunchedEffect(phoneIp, currentPath) {
        loadFiles(currentPath)
    }

    BackHandler(enabled = currentPath.isNotEmpty()) {
        currentPath = currentPath.substringBeforeLast("/", "")
    }

    val sortedFiles = remember(fileList, sortField, isAscending) {
        val dirs = fileList.filter { it.isDir }
        val files = fileList.filter { !it.isDir }
        val comparator: Comparator<FileItem> = when (sortField) {
            SortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.DATE -> compareBy { it.lastModified }
            SortField.SIZE -> compareBy { it.size }
        }
        val finalComp = if (isAscending) comparator else comparator.reversed()
        dirs.sortedWith(finalComp) + files.sortedWith(finalComp)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1117))
            .padding(16.dp)
    ) {
        // Top Toolbar (Samsung My Files Style)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF181D27))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (currentPath.isNotEmpty()) {
                    TvIconButton(icon = Icons.Default.ArrowBack, desc = "Back") {
                        currentPath = currentPath.substringBeforeLast("/", "")
                    }
                }
                Column {
                    Text(
                        text = if (currentPath.isEmpty()) "Internal Storage" else currentPath.substringAfterLast("/"),
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "/$currentPath (${sortedFiles.size} items)",
                        color = Color(0xFF8B949E),
                        fontSize = 12.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // Sort Field
                TvActionButton(
                    text = "Sort: ${sortField.name}",
                    icon = Icons.Default.Sort,
                    onClick = {
                        sortField = when (sortField) {
                            SortField.NAME -> SortField.DATE
                            SortField.DATE -> SortField.SIZE
                            SortField.SIZE -> SortField.NAME
                        }
                    }
                )
                // Asc / Desc
                TvIconButton(
                    icon = if (isAscending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                    desc = "Order"
                ) { isAscending = !isAscending }

                // View Size (List / Medium / Large)
                TvActionButton(
                    text = when (viewMode) {
                        ViewMode.LIST -> "List"
                        ViewMode.MEDIUM_GRID -> "Medium"
                        ViewMode.LARGE_GRID -> "Large"
                    },
                    icon = when (viewMode) {
                        ViewMode.LIST -> Icons.Default.ViewList
                        ViewMode.MEDIUM_GRID -> Icons.Default.GridView
                        ViewMode.LARGE_GRID -> Icons.Default.Apps
                    },
                    onClick = {
                        viewMode = when (viewMode) {
                            ViewMode.LIST -> ViewMode.MEDIUM_GRID
                            ViewMode.MEDIUM_GRID -> ViewMode.LARGE_GRID
                            ViewMode.LARGE_GRID -> ViewMode.LIST
                        }
                    }
                )

                TvIconButton(icon = Icons.Default.Refresh, desc = "Refresh") { loadFiles(currentPath) }
                TvIconButton(icon = Icons.Default.SystemUpdate, desc = "Update") { scope.launch { AppUpdater.checkAndUpdate(context) } }
                TvIconButton(icon = Icons.Default.QrCode, desc = "Disconnect") { notifyPhoneDisconnect(phoneIp, phonePort); phoneIp = null }
            }
        }

        Spacer(Modifier.height(14.dp))

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF4DA3FF))
            }
        } else if (sortedFiles.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("ફોલ્ડર ખાલી છે", color = Color(0xFF8B949E), fontSize = 18.sp)
            }
        } else {
            val onItemClick: (FileItem) -> Unit = { item ->
                if (item.isDir) {
                    currentPath = item.path
                } else {
                    selectedFile = item
                }
            }

            when (viewMode) {
                ViewMode.LIST -> {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(sortedFiles, key = { it.path }) { item ->
                            FileListRow(item, onClick = { onItemClick(item) })
                        }
                    }
                }
                ViewMode.MEDIUM_GRID -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(sortedFiles, key = { it.path }) { item ->
                            FileGridCard(item, isLarge = false, phoneIp = phoneIp!!, phonePort = phonePort, onClick = { onItemClick(item) })
                        }
                    }
                }
                ViewMode.LARGE_GRID -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(sortedFiles, key = { it.path }) { item ->
                            FileGridCard(item, isLarge = true, phoneIp = phoneIp!!, phonePort = phonePort, onClick = { onItemClick(item) })
                        }
                    }
                }
            }
        }
    }

    // File Action Dialog (Open / Download)
    selectedFile?.let { file ->
        val fileUrl = "http://$phoneIp:$phonePort/file?path=${URLEncoder.encode(file.path, "UTF-8")}"
        val ext = file.name.substringAfterLast(".", "").lowercase()
        val isImage = ext in listOf("jpg", "jpeg", "png", "webp", "gif")
        val isVideo = ext in listOf("mp4", "mkv", "webm", "3gp")
        val isApk = ext == "apk"

        AlertDialog(
            onDismissRequest = { selectedFile = null },
            containerColor = Color(0xFF1C222E),
            title = { Text(file.name, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Size: ${NetworkUtils.formatSize(file.size)}", color = Color(0xFFB0BAC9))
                    Text("Date: ${NetworkUtils.formatDate(file.lastModified)}", color = Color(0xFFB0BAC9))
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isImage) {
                        TvActionButton("જુઓ (View)", Icons.Default.Image) {
                            selectedFile = null
                            previewImageUrl = fileUrl
                        }
                    }
                    if (isVideo) {
                        TvActionButton("પ્લે કરો (Play)", Icons.Default.PlayArrow) {
                            selectedFile = null
                            previewVideoUrl = fileUrl
                        }
                    }
                    if (isApk) {
                        TvActionButton("ઇન્સ્ટોલ (Install)", Icons.Default.Android) {
                            selectedFile = null
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                                Toast.makeText(context, "પહેલા 'Install unknown apps' પરમિશન ચાલુ કરો", Toast.LENGTH_LONG).show()
                                val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(permIntent)
                            } else {
                                scope.launch {
                                    Toast.makeText(context, "APK ડાઉનલોડ થઈ રહી છે...", Toast.LENGTH_SHORT).show()
                                    val apkFile = withContext(Dispatchers.IO) {
                                        try {
                                            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                                            val outFile = File(dir, file.name)
                                            URL(fileUrl).openStream().use { input ->
                                                FileOutputStream(outFile).use { output -> input.copyTo(output) }
                                            }
                                            outFile
                                        } catch (e: Exception) { null }
                                    }
                                    if (apkFile != null && apkFile.exists()) {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apkFile)
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, "application/vnd.android.package-archive")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    } else {
                                        Toast.makeText(context, "APK ડાઉનલોડ ફેલ થયું", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    }
                    TvActionButton("ડાઉનલોડ (TV)", Icons.Default.Download) {
                        selectedFile = null
                        scope.launch {
                            Toast.makeText(context, "ડાઉનલોડ શરૂ થયું...", Toast.LENGTH_SHORT).show()
                            val ok = withContext(Dispatchers.IO) {
                                try {
                                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "QuickFileTV")
                                    dir.mkdirs()
                                    val outFile = File(dir, file.name)
                                    URL(fileUrl).openStream().use { input ->
                                        FileOutputStream(outFile).use { output -> input.copyTo(output) }
                                    }
                                    true
                                } catch (e: Exception) { false }
                            }
                            Toast.makeText(
                                context,
                                if (ok) "ડાઉનલોડ પૂર્ણ: Downloads/QuickFileTV/${file.name}" else "ડાઉનલોડ ફેલ થયું",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            },
            dismissButton = {
                TvActionButton("બંધ કરો", Icons.Default.Close) { selectedFile = null }
            }
        )
    }

    // Fullscreen Image Viewer
    previewImageUrl?.let { url ->
        Dialog(
            onDismissRequest = { previewImageUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { previewImageUrl = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = "Preview",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }

    // Fullscreen Video Player
    previewVideoUrl?.let { url ->
        Dialog(
            onDismissRequest = { previewVideoUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val mc = MediaController(ctx)
                            mc.setAnchorView(this)
                            setMediaController(mc)
                            setVideoURI(Uri.parse(url))
                            setOnPreparedListener { start() }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
fun FileListRow(item: FileItem, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color(0xFF24344D) else Color(0xFF161B22))
            .border(if (focused) 2.dp else 1.dp, if (focused) Color(0xFF4DA3FF) else Color(0xFF262C36), RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = getFileIcon(item),
            contentDescription = null,
            tint = if (item.isDir) Color(0xFFFFCA28) else Color(0xFF4DA3FF),
            modifier = Modifier.size(32.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(item.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(NetworkUtils.formatDate(item.lastModified), color = Color(0xFF8B949E), fontSize = 12.sp)
        }
        Text(
            text = if (item.isDir) "${item.size} items" else NetworkUtils.formatSize(item.size),
            color = Color(0xFFB0BAC9),
            fontSize = 13.sp
        )
    }
}

@Composable
fun FileGridCard(item: FileItem, isLarge: Boolean, phoneIp: String, phonePort: Int, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val ext = item.name.substringAfterLast(".", "").lowercase()
    val isImage = !item.isDir && ext in listOf("jpg", "jpeg", "png", "webp")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (isLarge) 190.dp else 135.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) Color(0xFF24344D) else Color(0xFF161B22))
            .border(if (focused) 2.dp else 1.dp, if (focused) Color(0xFF4DA3FF) else Color(0xFF262C36), RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (isImage) {
            val thumbUrl = "http://$phoneIp:$phonePort/file?path=${URLEncoder.encode(item.path, "UTF-8")}"
            AsyncImage(
                model = thumbUrl,
                contentDescription = item.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                imageVector = getFileIcon(item),
                contentDescription = null,
                tint = if (item.isDir) Color(0xFFFFCA28) else Color(0xFF4DA3FF),
                modifier = Modifier.size(if (isLarge) 64.dp else 44.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.name,
            color = Color.White,
            fontSize = if (isLarge) 16.sp else 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (item.isDir) "${item.size} items" else NetworkUtils.formatSize(item.size),
            color = Color(0xFF8B949E),
            fontSize = 11.sp
        )
    }
}

fun getFileIcon(item: FileItem) = when {
    item.isDir -> Icons.Default.Folder
    item.name.endsWith(".mp4", true) || item.name.endsWith(".mkv", true) -> Icons.Default.Movie
    item.name.endsWith(".mp3", true) || item.name.endsWith(".wav", true) -> Icons.Default.AudioFile
    item.name.endsWith(".jpg", true) || item.name.endsWith(".png", true) -> Icons.Default.Image
    item.name.endsWith(".apk", true) -> Icons.Default.Android
    item.name.endsWith(".pdf", true) -> Icons.Default.PictureAsPdf
    else -> Icons.Default.InsertDriveFile
}

@Composable
fun TvActionButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color(0xFF1A73E8) else Color(0xFF252D3D))
            .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun TvIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color(0xFF1A73E8) else Color(0xFF252D3D))
            .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(8.dp)
    ) {
        Icon(icon, contentDescription = desc, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}
