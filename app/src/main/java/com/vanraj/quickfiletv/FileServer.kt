package com.vanraj.quickfiletv

import android.os.Environment
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

object ServerHolder {
    private var server: FileServer? = null
    @Volatile var lastError: String? = null
    @Volatile var isRunning: Boolean = false

    @Synchronized
    fun start(port: Int = 8080, onDisconnect: (() -> Unit)? = null) {
        if (server != null && isRunning) return
        lastError = null
        val s = FileServer(port, onDisconnect)
        server = s
        s.start()
    }

    @Synchronized
    fun stop() {
        server?.stop()
        server = null
        isRunning = false
    }
}

class FileServer(private val port: Int = 8080, private val onDisconnect: (() -> Unit)? = null) {
    private var serverSocket: ServerSocket? = null
    @Volatile private var running = false
    private val executor = Executors.newCachedThreadPool()
    private val rootDir: File = Environment.getExternalStorageDirectory()

    fun start() {
        if (running) return
        running = true
        executor.execute {
            try {
                serverSocket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress("0.0.0.0", port))
                }
                ServerHolder.isRunning = true
                ServerHolder.lastError = null
                while (running) {
                    val client = serverSocket?.accept() ?: break
                    executor.execute { handleClient(client) }
                }
            } catch (e: Exception) {
                running = false
                ServerHolder.isRunning = false
                ServerHolder.lastError = e.message
            }
        }
    }

    fun stop() {
        running = false
        ServerHolder.isRunning = false
        try { serverSocket?.close() } catch (_: Exception) {}
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 15000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val out = socket.getOutputStream()
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val fullUrl = parts[1]
            var rangeHeader: String? = null
            var line = reader.readLine()
            while (!line.isNullOrEmpty()) {
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(":").trim()
                }
                line = reader.readLine()
            }

            when {
                fullUrl.startsWith("/ping") -> {
                    sendText(out, "200 OK", "text/plain", "OK")
                }
                fullUrl.startsWith("/disconnect") -> {
                    sendText(out, "200 OK", "text/plain", "BYE")
                    onDisconnect?.invoke()
                }
                fullUrl.startsWith("/list") -> {
                    val relPath = extractQueryParam(fullUrl, "path")
                    val target = resolveSafeFile(relPath)
                    val arr = JSONArray()
                    val list = target.listFiles() ?: emptyArray()
                    for (f in list) {
                        if (f.name.startsWith(".")) continue
                        val obj = JSONObject()
                        obj.put("name", f.name)
                        val itemRel = f.absolutePath.removePrefix(rootDir.absolutePath).trimStart('/')
                        obj.put("path", itemRel)
                        obj.put("isDir", f.isDirectory)
                        obj.put("size", if (f.isDirectory) (f.listFiles()?.size?.toLong() ?: 0L) else f.length())
                        obj.put("lastModified", f.lastModified())
                        arr.put(obj)
                    }
                    sendText(out, "200 OK", "application/json", arr.toString())
                }
                fullUrl.startsWith("/file") -> {
                    val relPath = extractQueryParam(fullUrl, "path")
                    val file = resolveSafeFile(relPath)
                    if (!file.exists() || file.isDirectory) {
                        sendText(out, "404 Not Found", "text/plain", "Not Found")
                    } else {
                        streamFile(out, file, rangeHeader)
                    }
                }
                else -> sendText(out, "404 Not Found", "text/plain", "Unknown")
            }
        } catch (_: Exception) {
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun extractQueryParam(url: String, key: String): String {
        val query = url.substringAfter("?", "")
        for (pair in query.split("&")) {
            val kv = pair.split("=", limit = 2)
            if (kv.size == 2 && kv[0] == key) {
                return try { URLDecoder.decode(kv[1], "UTF-8") } catch (_: Exception) { "" }
            }
        }
        return ""
    }

    private fun resolveSafeFile(relPath: String): File {
        val clean = relPath.trimStart('/')
        val target = if (clean.isEmpty()) rootDir else File(rootDir, clean)
        return if (target.canonicalPath.startsWith(rootDir.canonicalPath)) target else rootDir
    }

    private fun sendText(out: OutputStream, status: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status\r\n" +
                "Content-Type: $contentType; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: close\r\n\r\n"
        out.write(header.toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun streamFile(out: OutputStream, file: File, rangeHeader: String?) {
        val fileLen = file.length()
        val mime = guessMime(file.name)
        var start = 0L
        var end = fileLen - 1

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val range = rangeHeader.removePrefix("bytes=").split("-")
            start = range[0].toLongOrNull() ?: 0L
            if (range.size > 1 && range[1].isNotEmpty()) {
                end = range[1].toLongOrNull() ?: (fileLen - 1)
            }
        }
        if (start > end || start >= fileLen) start = 0L
        val contentLength = (end - start) + 1

        val status = if (rangeHeader != null) "206 Partial Content" else "200 OK"
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $status\r\n")
        sb.append("Content-Type: $mime\r\n")
        sb.append("Accept-Ranges: bytes\r\n")
        sb.append("Content-Length: $contentLength\r\n")
        if (rangeHeader != null) {
            sb.append("Content-Range: bytes $start-$end/$fileLen\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray())

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buffer = ByteArray(64 * 1024)
            var remaining = contentLength
            while (remaining > 0) {
                val read = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read <= 0) break
                out.write(buffer, 0, read)
                remaining -= read
            }
        }
        out.flush()
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast(".", "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "mp4", "mkv", "webm" -> "video/mp4"
            "mp3", "wav", "m4a" -> "audio/mpeg"
            "pdf" -> "application/pdf"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }
}

class TvPairServer(private val port: Int = 8081, private val onPhonePaired: (String, Int) -> Unit) {
    private var serverSocket: ServerSocket? = null
    @Volatile private var isRunning = false
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun start() {
        if (isRunning) return
        isRunning = true
        executor.execute {
            try {
                serverSocket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress("0.0.0.0", port))
                }
                while (isRunning) {
                    val client = serverSocket?.accept() ?: break
                    try {
                        client.soTimeout = 5000
                        val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                        val line = reader.readLine() ?: ""
                        // Drain remaining HTTP headers cleanly
                        var hdr = reader.readLine()
                        while (!hdr.isNullOrEmpty()) {
                            hdr = reader.readLine()
                        }

                        val url = line.split(" ").getOrNull(1) ?: ""
                        if (url.startsWith("/pair")) {
                            val query = url.substringAfter("?", "")
                            val params = query.split("&").associate {
                                val kv = it.split("=", limit = 2)
                                kv[0] to (kv.getOrNull(1) ?: "")
                            }
                            val remoteIp = client.inetAddress?.hostAddress?.removePrefix("::ffff:") ?: ""
                            val phoneIp = if (remoteIp.isNotEmpty() && remoteIp != "127.0.0.1") remoteIp else (params["ip"] ?: "")
                            val phonePort = params["port"]?.toIntOrNull() ?: 8080

                            val resp = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 2\r\nConnection: close\r\n\r\nOK"
                            client.getOutputStream().write(resp.toByteArray())
                            client.getOutputStream().flush()

                            if (phoneIp.isNotEmpty()) {
                                mainHandler.post { onPhonePaired(phoneIp, phonePort) }
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        try { client.close() } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {
                isRunning = false
            }
        }
    }

    fun stop() {
        isRunning = false
        try { serverSocket?.close() } catch (_: Exception) {}
    }
}
