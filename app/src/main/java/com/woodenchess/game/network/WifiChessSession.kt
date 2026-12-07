package com.woodenchess.game.network

import com.woodenchess.game.chess.ChessMove
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import com.woodenchess.game.chess.PieceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

enum class WifiRole {
    HOST,
    GUEST
}

enum class WifiStatus {
    IDLE,
    HOSTING,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class WifiSessionState(
    val status: WifiStatus = WifiStatus.IDLE,
    val localIp: String = "",
    val pin: String = "",
    val message: String = ""
)

sealed interface WifiCommand {
    data class Move(val move: ChessMove) : WifiCommand
    data object Restart : WifiCommand
    data object DrawClaim : WifiCommand
}

class WifiChessSession(
    val role: WifiRole,
    context: Context
) {
    companion object {
        const val PORT = 43127
    }

    private val job = SupervisorJob()
    private val ioScope = CoroutineScope(job + Dispatchers.IO)
    private val random = SecureRandom()
    private val sendLock = Any()
    private val wifiLock: WifiManager.WifiLock? =
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.let { manager ->
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                manager.createWifiLock(mode, "WoodenChess:WiFiGame").apply {
                    setReferenceCounted(false)
                }
            }

    @Volatile
    private var heartbeatJob: Job? = null

    private val _state = MutableStateFlow(WifiSessionState())
    val state = _state.asStateFlow()

    private val _incoming = MutableSharedFlow<WifiCommand>(extraBufferCapacity = 32)
    val incoming = _incoming.asSharedFlow()

    @Volatile
    private var closed = false

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var connection: Socket? = null

    @Volatile
    private var output: BufferedWriter? = null

    fun startHosting() {
        if (role != WifiRole.HOST || closed) return
        acquireWifiLock()

        _state.value = WifiSessionState(
            status = WifiStatus.CONNECTING,
            message = "Starting a private game room..."
        )

        ioScope.launch {
            try {
                val server = ServerSocket(PORT)
                serverSocket = server
                if (closed) {
                    server.close()
                    return@launch
                }
                val ip = findLocalIpv4()
                    ?: throw IOException("No Wi-Fi IP found. Connect this phone to Wi-Fi or enable its hotspot.")
                val pin = "%06d".format(random.nextInt(1_000_000))

                _state.value = WifiSessionState(
                    status = WifiStatus.HOSTING,
                    localIp = ip,
                    pin = pin,
                    message = "Waiting for the other player"
                )

                val peer = server.accept()
                connection = peer
                peer.tcpNoDelay = true
                peer.keepAlive = true

                val reader = BufferedReader(
                    InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8)
                )
                val writer = BufferedWriter(
                    OutputStreamWriter(peer.getOutputStream(), StandardCharsets.UTF_8)
                )

                val greeting = reader.readLine()
                if (greeting != "JOIN|$pin") {
                    writer.write("REJECT")
                    writer.newLine()
                    writer.flush()
                    peer.close()
                    throw IOException("Incorrect room PIN. Create a new room and try again.")
                }

                writer.write("ACCEPT")
                writer.newLine()
                writer.flush()

                connection = peer
                output = writer
                _state.value = _state.value.copy(
                    status = WifiStatus.CONNECTED,
                    message = "Opponent connected. You play White."
                )
                startHeartbeat()

                readMessages(reader)
            } catch (error: Exception) {
                heartbeatJob?.cancel()
                heartbeatJob = null
                releaseWifiLock()
                try {
                    connection?.close()
                } catch (_: Exception) {
                }
                try {
                    serverSocket?.close()
                } catch (_: Exception) {
                }
                output = null
                if (!closed) {
                    _state.value = _state.value.copy(
                        status = WifiStatus.ERROR,
                        message = describeNetworkError(error, "Could not start the Wi-Fi game.")
                    )
                }
            }
        }
    }

    fun connectToHost(hostIp: String, roomPin: String) {
        if (role != WifiRole.GUEST || closed) return

        val address = hostIp.trim()
        val pin = roomPin.trim()

        if (address.isBlank() || pin.length != 6 || !pin.all { it.isDigit() }) {
            _state.value = WifiSessionState(
                status = WifiStatus.ERROR,
                message = "Enter the host IP address and the 6-digit PIN."
            )
            return
        }

        _state.value = WifiSessionState(
            status = WifiStatus.CONNECTING,
            message = "Connecting to host..."
        )
        acquireWifiLock()

        ioScope.launch {
            try {
                val peer = Socket()
                connection = peer
                peer.tcpNoDelay = true
                peer.keepAlive = true
                peer.connect(InetSocketAddress(address, PORT), 8_000)

                val reader = BufferedReader(
                    InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8)
                )
                val writer = BufferedWriter(
                    OutputStreamWriter(peer.getOutputStream(), StandardCharsets.UTF_8)
                )

                writer.write("JOIN|$pin")
                writer.newLine()
                writer.flush()

                val response = reader.readLine()
                if (response != "ACCEPT") {
                    peer.close()
                    throw IOException("Host rejected the PIN. Check it and try again.")
                }

                connection = peer
                output = writer
                _state.value = WifiSessionState(
                    status = WifiStatus.CONNECTED,
                    message = "Connected. You play Black."
                )
                startHeartbeat()

                readMessages(reader)
            } catch (error: Exception) {
                heartbeatJob?.cancel()
                heartbeatJob = null
                releaseWifiLock()
                try {
                    connection?.close()
                } catch (_: Exception) {
                }
                output = null
                if (!closed) {
                    _state.value = _state.value.copy(
                        status = WifiStatus.ERROR,
                        message = describeNetworkError(error, "Could not connect to the host.")
                    )
                }
            }
        }
    }

    fun sendMove(move: ChessMove) {
        val promotion = move.promotion?.name ?: "-"
        sendLine("MOVE|${move.fromRow}|${move.fromCol}|${move.toRow}|${move.toCol}|$promotion")
    }

    fun sendRestart() {
        sendLine("RESTART")
    }

    fun sendDrawClaim() {
        sendLine("DRAW")
    }

    fun close() {
        if (closed) return
        sendLine("CLOSE")
        closed = true
        heartbeatJob?.cancel()
        heartbeatJob = null
        releaseWifiLock()

        try {
            connection?.close()
        } catch (_: Exception) {
        }

        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }

        connection = null
        serverSocket = null
        output = null
        job.cancel()
    }

    private fun sendLine(line: String) {
        synchronized(sendLock) {
            val writer = output ?: return
            try {
                writer.write(line)
                writer.newLine()
                writer.flush()
            } catch (error: Exception) {
                if (!closed) {
                    heartbeatJob?.cancel()
                    heartbeatJob = null
                    releaseWifiLock()
                    try {
                        connection?.close()
                    } catch (_: Exception) {
                    }
                    output = null
                    _state.value = _state.value.copy(
                        status = WifiStatus.ERROR,
                        message = describeNetworkError(error, "Connection lost. Please reconnect.")
                    )
                }
            }
        }
    }

    private suspend fun readMessages(reader: BufferedReader) {
        while (!closed) {
            val line = reader.readLine() ?: break
            when {
                line == "PING" -> sendLine("PONG")
                line == "PONG" -> Unit
                line == "RESTART" -> _incoming.emit(WifiCommand.Restart)
                line == "DRAW" -> _incoming.emit(WifiCommand.DrawClaim)
                line == "CLOSE" -> break
                line.startsWith("MOVE|") -> parseMove(line)?.let {
                    _incoming.emit(WifiCommand.Move(it))
                }
            }
        }

        heartbeatJob?.cancel()
        heartbeatJob = null
        releaseWifiLock()
        try {
            connection?.close()
        } catch (_: Exception) {
        }
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        connection = null
        serverSocket = null
        output = null

        if (!closed) {
            _state.value = _state.value.copy(
                status = WifiStatus.ERROR,
                message = "The other player disconnected."
            )
        }
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = ioScope.launch {
            while (!closed) {
                delay(8_000)
                if (closed) break
                sendLine("PING")
            }
        }
    }

    private fun acquireWifiLock() {
        runCatching {
            if (wifiLock?.isHeld != true) wifiLock?.acquire()
        }
    }

    private fun releaseWifiLock() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }

    private fun describeNetworkError(
        error: Exception,
        fallback: String
    ): String {
        val detail = error.message.orEmpty()

        return when {
            detail.contains("reset", ignoreCase = true) ||
                detail.contains("broken pipe", ignoreCase = true) ||
                detail.contains("socket closed", ignoreCase = true) ->
                "Connection reset. Keep both phones on the same Wi-Fi or hotspot, turn off VPN, and avoid guest Wi-Fi or AP isolation. Then reconnect."

            detail.contains("timed out", ignoreCase = true) ->
                "Connection timed out. Check the host IP, Wi-Fi signal and that both phones are on the same network."

            detail.isNotBlank() -> detail
            else -> fallback
        }
    }

    private fun parseMove(line: String): ChessMove? {
        val parts = line.split('|')
        if (parts.size != 6) return null

        val fromRow = parts[1].toIntOrNull() ?: return null
        val fromCol = parts[2].toIntOrNull() ?: return null
        val toRow = parts[3].toIntOrNull() ?: return null
        val toCol = parts[4].toIntOrNull() ?: return null

        if (
            fromRow !in 0..7 || fromCol !in 0..7 ||
            toRow !in 0..7 || toCol !in 0..7
        ) return null

        val promotion = if (parts[5] == "-") {
            null
        } else {
            runCatching { PieceType.valueOf(parts[5]) }.getOrNull()
                ?: return null
        }

        return ChessMove(fromRow, fromCol, toRow, toCol, promotion)
    }

    private fun findLocalIpv4(): String? {
        return try {
            val candidates = mutableListOf<Pair<Boolean, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces()

            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                if (!networkInterface.isUp || networkInterface.isLoopback) continue

                val interfaceName = networkInterface.name.lowercase()
                val displayName = networkInterface.displayName.lowercase()
                val name = "$interfaceName $displayName"
                val looksLikeWifi = name.contains("wlan") ||
                    name.contains("wifi") ||
                    name.contains("ap") ||
                    name.contains("softap") ||
                    name.contains("swlan")

                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (
                        address is Inet4Address &&
                        !address.isLoopbackAddress &&
                        !address.isLinkLocalAddress &&
                        address.isSiteLocalAddress
                    ) {
                        candidates.add(looksLikeWifi to address.hostAddress)
                    }
                }
            }

            candidates.firstOrNull { it.first }?.second
                ?: candidates.firstOrNull()?.second
        } catch (_: Exception) {
            null
        }
    }
}
