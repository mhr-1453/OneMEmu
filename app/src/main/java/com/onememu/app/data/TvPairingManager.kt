package com.onememu.app.data

import java.io.BufferedWriter
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

object TvPairingManager {
    private const val PREFIX = "ONEMEMU1"

    data class PairingInfo(val host: String, val port: Int, val token: String) {
        fun payload(): String = "$PREFIX|$host|$port|$token"
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var serverInfo: PairingInfo? = null

    @Volatile
    private var clientSocket: Socket? = null

    @Volatile
    private var clientWriter: BufferedWriter? = null

    @Volatile
    private var serverWriter: BufferedWriter? = null

    @Volatile
    private var serverPlatform: Platform? = null

    @Volatile
    var remotePlatform: Platform? = null
        private set

    @Volatile
    var connectedInfo: PairingInfo? = null
        private set

    @Volatile
    var maskListener: ((Int) -> Unit)? = null

    @Volatile
    var platformListener: ((Platform?) -> Unit)? = null

    private val clientExecutor = Executors.newSingleThreadExecutor()

    fun parsePayload(payload: String): PairingInfo? {
        val parts = payload.split('|')
        if (parts.size != 4 || parts[0] != PREFIX) return null
        val port = parts[2].toIntOrNull() ?: return null
        if (port !in 1..65535 || parts[1].isBlank() || parts[3].isBlank()) return null
        return PairingInfo(parts[1], port, parts[3])
    }

    fun currentServerInfo(): PairingInfo? = serverInfo

    fun isServerRunning(): Boolean = serverSocket?.isClosed == false

    fun startServer(): PairingInfo {
        stopServer()
        val host = localIpv4() ?: throw IllegalStateException("No local network address")
        val token = UUID.randomUUID().toString().replace("-", "")
        val socket = ServerSocket(0, 1, InetAddress.getByName(host))
        val info = PairingInfo(host, socket.localPort, token)
        serverSocket = socket
        serverInfo = info
        thread(name = "OneMEmuTvServer", isDaemon = true) { acceptLoop(socket, info) }
        return info
    }

    private fun acceptLoop(server: ServerSocket, info: PairingInfo) {
        while (!server.isClosed) {
            try {
                server.accept().use { client ->
                    val reader = client.getInputStream().bufferedReader(Charsets.UTF_8)
                    val writer = client.getOutputStream().bufferedWriter(Charsets.UTF_8)
                    val hello = reader.readLine()
                    if (hello != "HELLO ${info.token}") {
                        writer.write("ERR\n")
                        writer.flush()
                        return@use
                    }
                    writer.write("OK\n")
                    writer.flush()
                    serverWriter = writer
                    try {
                        serverPlatform?.let { platform ->
                            writer.write("PLATFORM ${platform.name}\n")
                            writer.flush()
                        }
                        maskListener?.invoke(0)
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.startsWith("MASK ")) {
                                val mask = line.substring(5).toIntOrNull() ?: 0
                                maskListener?.invoke(mask)
                            }
                        }
                    } finally {
                        if (serverWriter === writer) serverWriter = null
                    }
                }
            } catch (_: Exception) {
            }
            if (!server.isClosed) maskListener?.invoke(0)
        }
    }

    fun stopServer() {
        val socket = serverSocket
        serverSocket = null
        serverInfo = null
        serverWriter = null
        maskListener?.invoke(0)
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    fun connect(info: PairingInfo): Boolean {
        disconnect()
        return try {
            val socket = Socket()
            socket.connect(InetSocketAddress(info.host, info.port), 5000)
            val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
            val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
            writer.write("HELLO ${info.token}\n")
            writer.flush()
            if (reader.readLine() != "OK") {
                socket.close()
                false
            } else {
                clientSocket = socket
                clientWriter = writer
                connectedInfo = info
                remotePlatform = null
                thread(name = "OneMEmuPlatformReader", isDaemon = true) {
                    try {
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.startsWith("PLATFORM ")) {
                                val value = line.substring(9)
                                val platform = if (value == "NONE") {
                                    null
                                } else {
                                    runCatching { Platform.valueOf(value) }.getOrNull()
                                }
                                remotePlatform = platform
                                platformListener?.invoke(platform)
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun setPlatform(platform: Platform?) {
        serverPlatform = platform
        val writer = serverWriter ?: return
        clientExecutor.execute {
            try {
                writer.write("PLATFORM ${platform?.name ?: "NONE"}\n")
                writer.flush()
            } catch (_: Exception) {
                serverWriter = null
            }
        }
    }

    fun sendMask(mask: Int) {
        val writer = clientWriter ?: return
        clientExecutor.execute {
            try {
                writer.write("MASK $mask\n")
                writer.flush()
            } catch (_: Exception) {
                connectedInfo = null
                clientWriter = null
                try {
                    clientSocket?.close()
                } catch (_: Exception) {
                }
                clientSocket = null
            }
        }
    }

    fun disconnect() {
        connectedInfo = null
        remotePlatform = null
        platformListener?.invoke(null)
        val socket = clientSocket
        clientSocket = null
        clientWriter = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    fun localIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            val candidates = mutableListOf<Pair<Boolean, String>>()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is Inet4Address && !address.isLoopbackAddress) {
                        val preferred = iface.name.startsWith("wlan") || iface.name.startsWith("eth")
                        candidates.add(preferred to address.hostAddress)
                    }
                }
            }
            candidates.firstOrNull { it.first }?.second ?: candidates.firstOrNull()?.second
        } catch (_: Exception) {
            null
        }
    }
}
