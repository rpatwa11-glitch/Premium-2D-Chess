package com.woodenchess.game.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.woodenchess.game.chess.ChessMove
import com.woodenchess.game.chess.PieceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

enum class WifiRole {
    HOST,
    GUEST
}

enum class WifiStatus {
    IDLE,
    STARTING,
    HOSTING,
    DISCOVERING,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class WifiHost(
    val serviceName: String,
    val address: String,
    val port: Int
)

data class WifiSessionState(
    val status: WifiStatus = WifiStatus.IDLE,
    val message: String = "",
    val hosts: List<WifiHost> = emptyList()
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
        private const val SERVICE_TYPE = "_woodenchess._tcp."
    }

    private val job = SupervisorJob()
    private val ioScope = CoroutineScope(job + Dispatchers.IO)
    private val random = SecureRandom()
    private val sendLock = Any()
    private val nsdManager =
        context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val wifiLock: WifiManager.WifiLock? =
        wifiManager?.let { manager ->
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

    private val multicastLock: WifiManager.MulticastLock? =
        wifiManager?.createMulticastLock("WoodenChess:NSD").apply {
            this?.setReferenceCounted(false)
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

    @Volatile
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    @Volatile
    private var registrationListener: NsdManager.RegistrationListener? = null

    @Volatile
    private var registeredService: NsdServiceInfo? = null

    private val resolvingNames = ConcurrentHashMap.newKeySet<String>()

    fun startHosting() {
        if (role != WifiRole.HOST || closed) return

        acquireNetworkLocks()
        _state.value = WifiSessionState(
            status = WifiStatus.STARTING,
            message = "Making this phone visible to nearby players..."
        )

        ioScope.launch {
            try {
                val server = ServerSocket(PORT)
                serverSocket = server
                if (closed) {
                    server.close()
                    return@launch
                }

                val model = Build.MODEL
                    .filter { it.isLetterOrDigit() || it == '-' }
                    .take(14)
                    .ifBlank { "Android" }

                val service = NsdServiceInfo().apply {
                    serviceName = "WoodenChess-$model"
                    serviceType = SERVICE_TYPE
                    port = PORT
                }

                val listener = object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(info: NsdServiceInfo) {
                        registeredService = info
                        if (!closed) {
                            _state.value = WifiSessionState(
                                status = WifiStatus.HOSTING,
                                message = "Game found nearby. Waiting for the other player."
                            )
                        }
                    }

                    override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                        if (!closed) {
                            _state.value = WifiSessionState(
                                status = WifiStatus.ERROR,
                                message = "Could not advertise this game (NSD error $errorCode). Check Wi-Fi and try again."
                            )
                        }
                        runCatching { server.close() }
                    }

                    override fun onServiceUnregistered(info: NsdServiceInfo) = Unit

                    override fun onUnregistrationFailed(
                        info: NsdServiceInfo,
                        errorCode: Int
                    ) = Unit
                }

                registrationListener = listener
                nsdManager.registerService(
                    service,
                    NsdManager.PROTOCOL_DNS_SD,
                    listener
                )

                while (!closed) {
                    val peer = server.accept()
                    peer.tcpNoDelay = true
                    peer.keepAlive = true
                    peer.soTimeout = 8_000

                    try {
                        val reader = BufferedReader(
                            InputStreamReader(
                                peer.getInputStream(),
                                StandardCharsets.UTF_8
                            )
                        )
                        val writer = BufferedWriter(
                            OutputStreamWriter(
                                peer.getOutputStream(),
                                StandardCharsets.UTF_8
                            )
                        )

                        if (reader.readLine() == "HELLO|WOODEN_CHESS|1") {
                            writer.write("ACCEPT")
                            writer.newLine()
                            writer.flush()
                            peer.soTimeout = 0

                            connection = peer
                            output = writer
                            _state.value = _state.value.copy(
                                status = WifiStatus.CONNECTED,
                                message = "Opponent connected. You play White."
                            )
                            startHeartbeat()
                            readMessages(reader)
                            break
                        }
                    } catch (_: Exception) {
                        // Ignore unrelated or incomplete local-network connections.
                    }

                    if (connection !== peer) {
                        runCatching { peer.close() }
                    }
                }
            } catch (error: Exception) {
                if (!closed) {
                    failSession(
                        describeNetworkError(error, "Could not host the Wi-Fi game.")
                    )
                }
            }
        }
    }

    fun startDiscovery() {
        if (role != WifiRole.GUEST || closed) return
        acquireNetworkLocks()

        _state.value = WifiSessionState(
            status = WifiStatus.DISCOVERING,
            message = "Searching for Wooden Chess games on this Wi-Fi..."
        )

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                if (!closed) {
                    _state.value = _state.value.copy(
                        status = WifiStatus.DISCOVERING,
                        message = "Searching for nearby hosts..."
                    )
                }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (
                    closed ||
                    !serviceInfo.serviceType.contains("_woodenchess._tcp")
                ) return

                val name = serviceInfo.serviceName
                if (!resolvingNames.add(name)) return

                @Suppress("DEPRECATION")
                nsdManager.resolveService(
                    serviceInfo,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            resolvingNames.remove(name)
                        }

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            resolvingNames.remove(name)
                            val address = info.host?.hostAddress ?: return
                            if (closed || info.port <= 0) return

                            val host = WifiHost(
                                serviceName = info.serviceName,
                                address = address,
                                port = info.port
                            )
                            val updated = (_state.value.hosts.filterNot {
                                it.serviceName == host.serviceName
                            } + host)

                            _state.value = _state.value.copy(
                                status = WifiStatus.DISCOVERING,
                                message = "Wooden Chess host found. Tap Connect to play.",
                                hosts = updated
                            )
                        }
                    }
                )
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val updated = _state.value.hosts.filterNot {
                    it.serviceName == serviceInfo.serviceName
                }
                _state.value = _state.value.copy(hosts = updated)
                resolvingNames.remove(serviceInfo.serviceName)
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                failSession(
                    "Could not search this Wi-Fi network (NSD error $errorCode)."
                )
                stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager.stopServiceDiscovery(this) }
            }
        }

        discoveryListener = listener
        try {
            nsdManager.discoverServices(
                SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
        } catch (error: Exception) {
            failSession(
                describeNetworkError(error, "Could not search for nearby games.")
            )
        }
    }

    fun connectToHost(host: WifiHost) {
        if (role != WifiRole.GUEST || closed) return
        stopDiscovery()

        _state.value = _state.value.copy(
            status = WifiStatus.CONNECTING,
            message = "Connecting to ${host.serviceName}..."
        )

        ioScope.launch {
            try {
                val peer = Socket()
                connection = peer
                peer.tcpNoDelay = true
                peer.keepAlive = true
                peer.connect(InetSocketAddress(host.address, host.port), 8_000)
                peer.soTimeout = 8_000

                val reader = BufferedReader(
                    InputStreamReader(peer.getInputStream(), StandardCharsets.UTF_8)
                )
                val writer = BufferedWriter(
                    OutputStreamWriter(peer.getOutputStream(), StandardCharsets.UTF_8)
                )

                writer.write("HELLO|WOODEN_CHESS|1")
                writer.newLine()
                writer.flush()

                if (reader.readLine() != "ACCEPT") {
                    throw IOException("The selected host did not accept the connection.")
                }

                peer.soTimeout = 0
                output = writer
                _state.value = _state.value.copy(
                    status = WifiStatus.CONNECTED,
                    message = "Connected. You play Black."
                )
                startHeartbeat()
                readMessages(reader)
            } catch (error: Exception) {
                if (!closed) {
                    failSession(
                        describeNetworkError(error, "Could not connect to the selected host.")
                    )
                }
            }
        }
    }

    fun sendMove(move: ChessMove) {
        val promotion = move.promotion?.name ?: "-"
        sendLine(
            "MOVE|${move.fromRow}|${move.fromCol}|${move.toRow}|${move.toCol}|$promotion"
        )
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
        stopDiscovery()
        unregisterService()

        runCatching { connection?.close() }
        runCatching { serverSocket?.close() }

        connection = null
        serverSocket = null
        output = null
        releaseNetworkLocks()
        job.cancel()
    }

    private fun stopDiscovery() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { nsdManager.stopServiceDiscovery(listener) }
    }

    private fun unregisterService() {
        val listener = registrationListener ?: return
        registrationListener = null
        registeredService = null
        runCatching { nsdManager.unregisterService(listener) }
    }

    private fun acquireNetworkLocks() {
        runCatching {
            if (wifiLock?.isHeld != true) wifiLock?.acquire()
        }
        runCatching {
            if (multicastLock?.isHeld != true) multicastLock?.acquire()
        }
    }

    private fun releaseNetworkLocks() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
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
                    failSession(
                        describeNetworkError(error, "Connection lost. Please reconnect.")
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
        if (!closed) {
            failSession("The other player disconnected. Search again to reconnect.")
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

    private fun failSession(message: String) {
        if (closed) return

        _state.value = _state.value.copy(
            status = WifiStatus.ERROR,
            message = message
        )
        heartbeatJob?.cancel()
        heartbeatJob = null
        stopDiscovery()
        unregisterService()
        runCatching { connection?.close() }
        runCatching { serverSocket?.close() }
        connection = null
        serverSocket = null
        output = null
        releaseNetworkLocks()
    }

    private fun describeNetworkError(error: Exception, fallback: String): String {
        val detail = error.message.orEmpty()

        return when {
            detail.contains("reset", ignoreCase = true) ||
                detail.contains("broken pipe", ignoreCase = true) ||
                detail.contains("socket closed", ignoreCase = true) ->
                "Connection reset. Keep both phones on the same hotspot or Wi-Fi, turn off VPN, and avoid guest Wi-Fi or AP isolation. Then search again."

            detail.contains("timed out", ignoreCase = true) ->
                "Connection timed out. Check that both phones are on the same hotspot or Wi-Fi."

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
}
