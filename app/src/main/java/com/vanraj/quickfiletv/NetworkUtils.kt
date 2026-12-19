package com.vanraj.quickfiletv

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object NetworkUtils {

    fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var wifiIp: String? = null
            var local192Ip: String? = null
            var fallbackIp: String? = null

            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                if (name.contains("rmnet") || name.contains("ccmni") || name.contains("tun") || name.contains("dummy")) continue

                for (addr in intf.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.")) {
                            local192Ip = ip
                            if (name.contains("wlan") || name.contains("ap") || name.contains("swlan")) {
                                return ip
                            }
                        }
                        if (name.contains("wlan") || name.contains("ap") || name.contains("eth")) {
                            wifiIp = ip
                        }
                        if (fallbackIp == null) fallbackIp = ip
                    }
                }
            }
            return local192Ip ?: wifiIp ?: fallbackIp ?: "127.0.0.1"
        } catch (e: Exception) {
            return "127.0.0.1"
        }
    }

    fun getGatewayIp(context: Context): String? {
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val gw = wm.dhcpInfo?.gateway ?: 0
            if (gw == 0) return null
            "${gw and 0xFF}.${gw shr 8 and 0xFF}.${gw shr 16 and 0xFF}.${gw shr 24 and 0xFF}"
        } catch (_: Exception) {
            null
        }
    }

    private fun pingPhone(ip: String, port: Int = 8080): Boolean {
        return try {
            val conn = URL("http://$ip:$port/ping").openConnection() as HttpURLConnection
            conn.connectTimeout = 1000
            conn.readTimeout = 1000
            conn.responseCode == 200
        } catch (_: Exception) {
            false
        }
    }

    fun discoverPhoneIp(context: Context): String? {
        // 1. Instant check: Phone Hotspot Gateway IP (e.g., 192.168.43.1)
        val gw = getGatewayIp(context)
        if (!gw.isNullOrEmpty() && pingPhone(gw, 8080)) {
            return gw
        }

        // 2. Fallback: UDP Broadcast Auto-Discovery (works on any Wi-Fi / Router)
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket()
            socket.broadcast = true
            socket.soTimeout = 1500
            val sendData = "QUICKFILE_DISCOVER".toByteArray()
            val sendPacket = DatagramPacket(sendData, sendData.size, InetAddress.getByName("255.255.255.255"), 8082)
            socket.send(sendPacket)

            val buf = ByteArray(128)
            val recvPacket = DatagramPacket(buf, buf.size)
            socket.receive(recvPacket)
            val msg = String(recvPacket.data, 0, recvPacket.length)
            if (msg.startsWith("QUICKFILE_OK")) {
                return recvPacket.address.hostAddress
            }
        } catch (_: Exception) {
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }
        return null
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun formatDate(millis: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        return sdf.format(Date(millis))
    }
}
