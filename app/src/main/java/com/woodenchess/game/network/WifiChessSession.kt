package com.woodenchess.game.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import com.woodenchess.game.chess.ChessMove
import com.woodenchess.game.chess.PieceColor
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
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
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
    data class Sync(
        val moves: List<ChessMove>,
        val whiteMillis: Long,
        val blackMillis: Long,
        val activeColor: PieceColor
    ) : WifiCommand
    data object SyncRequest : WifiCommand
    data object Restart : WifiCommand
    data object DrawClaim : WifiCommand
}

class WifiChessSession(
    val role: WifiRole,
    context: Context
) {
    companion object {
        const val PORT = 43127
        private const val DISCOVERY_PORT = 43128
        private const val SERVICE_TYPE = "_woodenchess._tcp."
        private const val DISCOVERY_QUERY = "FIND|WOODEN_CHESS|1"
    }

    private val job = SupervisorJob()
    private val ioScope = CoroutineScope(job + Dispatchers.IO)
    private val sendLock = Any()
    private val stateLock = Any()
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
        wifiManager?.createMulticastLock("WoodenChess:NSD")?.apply {
            setReferenceCounted(false)
        }

    private val cpuWakeLock: PowerManager.WakeLock? =
        (context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WoodenChess:LanGame")?.apply {
                setReferenceCounted(false)
            }

    @Volatile
    private var heartbeatJob: Job? = null

    @Volatile
    private var lastInboundAtNanos: Long = 0L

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
    private var broadcastResponderJob: Job? = null

    @Volatile
    private var broadcastResponderSocket: DatagramSocket? = null

    @Volatile
    private var broadcastScannerJob: Job? = null

    @Volatile
    private var broadcastScannerSocket: DatagramSocket? = null

    @Volatile
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    @Volatile
    private var discoveryGeneration: Long = 0L

    @Volatile
    private var registrationListener: NsdManager.RegistrationListener? = null

    @Volatile
    private var registeredService: NsdServiceInfo? = null

    private val resolvingNames = ConcurrentHashMap.newKeySet<String>()

    private fun registerHostService(serviceName: String) {
        if (closed) return

        val service = NsdServiceInfo().apply {
            this.serviceName = serviceName
            serviceType = SERVICE_TYPE
            port = PORT
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredService = info
                synchronized(stateLock) {
                    if (
                        !closed &&
                        _state.value.status in setOf(WifiStatus.STARTING, WifiStatus.HOSTING)
                    ) {
                        _state.value = _state.value.copy(
                            status = WifiStatus.HOSTING,
                            message = "Host is visible. Waiting for the other player."
                        )
                    }
                }
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                synchronized(stateLock) {
                    if (!closed && _state.value.status != WifiStatus.CONNECTED) {
                        _state.value = _state.value.copy(
                            status = WifiStatus.HOSTING,
                            message = "Host is running. Nearby search is using local Wi-Fi fallback."
                        )
                    }
                }
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(
                info: NsdServiceInfo,
                errorCode: Int
            ) = Unit
        }

        registrationListener = listener
        try {
            nsdManager.registerService(
                service,
                NsdManager.PROTOCOL_DNS_SD,
                listener
            )
        } catch (_: Exception) {
            synchronized(stateLock) {
                if (_state.value.status != WifiStatus.CONNECTED) {
                    _state.value = _state.value.copy(
                        status = WifiStatus.HOSTING,
                        message = "Host is running. Nearby search is using local Wi-Fi fallback."
                    )
                }
            }
        }
    }

    private fun publishDiscoveredHost(
        host: WifiHost,
        generation: Long? = null
    ) {
        synchronized(stateLock) {
            val current = _state.value
            if (
                closed ||
                role != WifiRole.GUEST ||
                current.status != WifiStatus.DISCOVERING ||
                (generation != null && generation != discoveryGeneration)
            ) return

            val updated = (
                current.hosts.filterNot {
                    it.address == host.address && it.port == host.port
                } + host
            )
            _state.value = current.copy(
                message = "Wooden Chess host found. Connecting automatically...",
                hosts = updated
            )
        }
    }

    private fun closePeerConnection() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        val peer = connection
        connection = null
        output = null
        runCatching { peer?.close() }
    }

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

                val serviceName = "WoodenChess-$model"
                startBroadcastResponder(serviceName)
                registerHostService(serviceName)

                while (!closed) {
                    val peer = server.accept()
                    peer.tcpNoDelay = true
                    peer.keepAlive = true
                    peer.soTimeout = 8_000

                    var accepted = false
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
                            accepted = true
                            stopBroadcastResponder()
                            unregisterService()
                            synchronized(stateLock) {
                                _state.value = _state.value.copy(
                                    status = WifiStatus.CONNECTED,
                                    message = "Opponent connected. You play White."
                                )
                            }
                            lastInboundAtNanos = System.nanoTime()
                            startHeartbeat()
                            val disconnectReason = readMessages(reader)

                            if (!closed) {
                                closePeerConnection()
                                synchronized(stateLock) {
                                    _state.value = WifiSessionState(
                                        status = WifiStatus.HOSTING,
                                        message = "Opponent disconnected: $disconnectReason. Waiting for another player..."
                                    )
                                }
                                startBroadcastResponder(serviceName)
                                registerHostService(serviceName)
                            }
                        }
                    } catch (error: Exception) {
                        if (!closed && accepted) {
                            closePeerConnection()
                            synchronized(stateLock) {
                                _state.value = WifiSessionState(
                                    status = WifiStatus.HOSTING,
                                    message = "Player disconnected. Waiting for another player..."
                                )
                            }
                            startBroadcastResponder(serviceName)
                            registerHostService(serviceName)
                        }
                    } finally {
                        if (!accepted) runCatching { peer.close() }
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

    fun startDiscovery(
        initialMessage: String = "Searching for Wooden Chess games on this Wi-Fi..."
    ) {
        if (role != WifiRole.GUEST || closed) return
        val generation = ++discoveryGeneration
        acquireNetworkLocks()

        _state.value = WifiSessionState(
            status = WifiStatus.DISCOVERING,
            message = initialMessage
        )
        startBroadcastScanner()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                synchronized(stateLock) {
                    if (
                        !closed &&
                        generation == discoveryGeneration &&
                        _state.value.status == WifiStatus.DISCOVERING &&
                        initialMessage == "Searching for Wooden Chess games on this Wi-Fi..."
                    ) {
                        _state.value = _state.value.copy(
                            message = "Searching for nearby hosts..."
                        )
                    }
                }
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (
                    closed ||
                    generation != discoveryGeneration ||
                    _state.value.status != WifiStatus.DISCOVERING ||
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
                            if (
                                closed ||
                                generation != discoveryGeneration ||
                                _state.value.status != WifiStatus.DISCOVERING
                            ) return
                            val address = info.host
                                ?.takeIf { it is Inet4Address }
                                ?.hostAddress
                                ?: return
                            if (closed || info.port <= 0) return

                            val host = WifiHost(
                                serviceName = info.serviceName,
                                address = address,
                                port = info.port
                            )
                            publishDiscoveredHost(host, generation)
                        }
                    }
                )
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (
                    closed ||
                    generation != discoveryGeneration ||
                    _state.value.status != WifiStatus.DISCOVERING
                ) return
                val updated = _state.value.hosts.filterNot {
                    it.serviceName == serviceInfo.serviceName
                }
                _state.value = _state.value.copy(hosts = updated)
                resolvingNames.remove(serviceInfo.serviceName)
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                synchronized(stateLock) {
                    if (
                        !closed &&
                        generation == discoveryGeneration &&
                        _state.value.status == WifiStatus.DISCOVERING
                    ) {
                        _state.value = _state.value.copy(
                            message = "Using local Wi-Fi search fallback (NSD error $errorCode)..."
                        )
                    }
                }
                if (generation == discoveryGeneration) stopDiscovery()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (generation == discoveryGeneration && discoveryListener === this) {
                    discoveryListener = null
                }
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
            synchronized(stateLock) {
                if (
                    !closed &&
                    generation == discoveryGeneration &&
                    _state.value.status == WifiStatus.DISCOVERING
                ) {
                    _state.value = _state.value.copy(
                        message = "Android service discovery unavailable. Continuing with hotspot broadcast search."
                    )
                }
            }
            if (generation == discoveryGeneration) stopDiscovery()
        }
    }

    fun connectToHost(host: WifiHost) {
        val shouldConnect = synchronized(stateLock) {
            val currentState = _state.value
            if (
                role != WifiRole.GUEST ||
                closed ||
                currentState.status != WifiStatus.DISCOVERING ||
                currentState.hosts.none {
                    it.address == host.address && it.port == host.port
                }
            ) {
                false
            } else {
                _state.value = currentState.copy(
                    status = WifiStatus.CONNECTING,
                    message = "Connecting to ${host.serviceName}..."
                )
                true
            }
        }
        if (!shouldConnect) return

        stopDiscovery()
        stopBroadcastScanner()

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
                    throw IOException(
                        "The phones may be running different Wooden Chess versions. Install the same latest APK on both phones and try again."
                    )
                }

                peer.soTimeout = 0
                output = writer
                synchronized(stateLock) {
                    _state.value = _state.value.copy(
                        status = WifiStatus.CONNECTED,
                        message = "Connected. You play Black."
                    )
                }
                lastInboundAtNanos = System.nanoTime()
                startHeartbeat()
                val disconnectReason = readMessages(reader)

                if (!closed) {
                    closePeerConnection()
                    val searchMessage =
                        "Connection ended: $disconnectReason. Searching again..."
                    synchronized(stateLock) {
                        _state.value = WifiSessionState(
                            status = WifiStatus.DISCOVERING,
                            message = searchMessage,
                            hosts = emptyList()
                        )
                    }
                    delay(1_500)
                    if (!closed) startDiscovery(initialMessage = searchMessage)
                }
            } catch (error: Exception) {
                closePeerConnection()
                if (!closed) {
                    val reason = describeNetworkError(
                        error,
                        "Could not connect to the selected host."
                    )
                    val searchMessage = "$reason Searching again automatically..."
                    synchronized(stateLock) {
                        _state.value = WifiSessionState(
                            status = WifiStatus.DISCOVERING,
                            message = searchMessage,
                            hosts = emptyList()
                        )
                    }
                    delay(2_000)
                    if (!closed) startDiscovery(initialMessage = searchMessage)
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

    fun sendSyncRequest() {
        sendLine("SYNC_REQUEST")
    }

    fun sendSync(
        moves: List<ChessMove>,
        whiteMillis: Long,
        blackMillis: Long,
        activeColor: PieceColor
    ) {
        val encodedMoves = moves.joinToString(";") { move ->
            listOf(
                move.fromRow,
                move.fromCol,
                move.toRow,
                move.toCol,
                move.promotion?.name ?: "-"
            ).joinToString(",")
        }
        sendLine(
            "SYNC|$whiteMillis|$blackMillis|${activeColor.name}|$encodedMoves"
        )
    }

    fun close() {
        if (closed) return
        sendLine("CLOSE")
        closed = true

        heartbeatJob?.cancel()
        heartbeatJob = null
        stopDiscovery()
        stopBroadcastScanner()
        stopBroadcastResponder()
        unregisterService()

        runCatching { connection?.close() }
        runCatching { serverSocket?.close() }

        connection = null
        serverSocket = null
        output = null
        releaseNetworkLocks()
        job.cancel()
    }

    private fun startBroadcastResponder(serviceName: String) {
        broadcastResponderJob?.cancel()
        broadcastResponderJob = ioScope.launch {
            var socket: DatagramSocket? = null
            try {
                val activeSocket = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
                socket = activeSocket
                broadcastResponderSocket = activeSocket
                val buffer = ByteArray(256)

                while (!closed) {
                    val request = DatagramPacket(buffer, buffer.size)
                    activeSocket.receive(request)
                    val query = String(
                        request.data,
                        request.offset,
                        request.length,
                        StandardCharsets.UTF_8
                    )

                    if (query == DISCOVERY_QUERY) {
                        val replyText = "HOST|$serviceName|$PORT"
                        val reply = replyText.toByteArray(StandardCharsets.UTF_8)
                        activeSocket.send(
                            DatagramPacket(
                                reply,
                                reply.size,
                                request.address,
                                request.port
                            )
                        )
                    }
                }
            } catch (error: Exception) {
                if (!closed && error !is java.net.SocketException) {
                    _state.value = _state.value.copy(
                        message = "Host is running; broadcast fallback unavailable. Nearby search will also try NSD."
                    )
                }
            } finally {
                if (broadcastResponderSocket === socket) {
                    broadcastResponderSocket = null
                }
                runCatching { socket?.close() }
            }
        }
    }

    private fun startBroadcastScanner() {
        broadcastScannerJob?.cancel()
        broadcastScannerJob = ioScope.launch {
            while (!closed && _state.value.status == WifiStatus.DISCOVERING) {
                val targets = findBroadcastTargets()
                for ((localAddress, broadcastAddress) in targets) {
                    if (closed || _state.value.status != WifiStatus.DISCOVERING) break

                    var socket: DatagramSocket? = null
                    try {
                        val activeSocket = DatagramSocket(null).apply {
                            reuseAddress = true
                            broadcast = true
                            soTimeout = 450
                            bind(InetSocketAddress(localAddress, 0))
                        }
                        socket = activeSocket
                        broadcastScannerSocket = activeSocket

                        val query = DISCOVERY_QUERY.toByteArray(StandardCharsets.UTF_8)
                        activeSocket.send(
                            DatagramPacket(
                                query,
                                query.size,
                                broadcastAddress,
                                DISCOVERY_PORT
                            )
                        )

                        val responseBytes = ByteArray(256)
                        val response = DatagramPacket(responseBytes, responseBytes.size)
                        activeSocket.receive(response)
                        parseBroadcastHost(
                            String(
                                response.data,
                                response.offset,
                                response.length,
                                StandardCharsets.UTF_8
                            ),
                            response.address.hostAddress
                        )
                    } catch (_: java.net.SocketTimeoutException) {
                        // No host replied on this interface during this scan.
                    } catch (_: Exception) {
                        // Keep trying other active network interfaces.
                    } finally {
                        if (broadcastScannerSocket === socket) {
                            broadcastScannerSocket = null
                        }
                        runCatching { socket?.close() }
                    }
                }
                delay(1_500)
            }
        }
    }

    private fun findBroadcastTargets(): List<Pair<InetAddress, InetAddress>> {
        return try {
            val wifiTargets = mutableListOf<Pair<InetAddress, InetAddress>>()
            val otherTargets = mutableListOf<Pair<InetAddress, InetAddress>>()
            val limitedBroadcast = InetAddress.getByName("255.255.255.255")
            val interfaces = NetworkInterface.getNetworkInterfaces()

            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                if (!networkInterface.isUp || networkInterface.isLoopback) continue

                val interfaceName = (
                    networkInterface.name + " " + networkInterface.displayName
                ).lowercase()
                val isWifiInterface =
                    interfaceName.contains("wlan") ||
                    interfaceName.contains("wifi") ||
                    interfaceName.contains("ap") ||
                    interfaceName.contains("swlan") ||
                    interfaceName.contains("softap")

                for (interfaceAddress in networkInterface.interfaceAddresses) {
                    val local = interfaceAddress.address
                    val broadcast = interfaceAddress.broadcast ?: limitedBroadcast

                    if (
                        local is Inet4Address &&
                        broadcast is Inet4Address &&
                        !local.isLoopbackAddress &&
                        !local.isLinkLocalAddress &&
                        local.isSiteLocalAddress
                    ) {
                        val target = local to broadcast
                        if (isWifiInterface) {
                            wifiTargets.add(target)
                        } else {
                            otherTargets.add(target)
                        }
                    }
                }
            }

            (wifiTargets + otherTargets).distinctBy {
                "${it.first.hostAddress}|${it.second.hostAddress}"
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseBroadcastHost(message: String, address: String?) {
        if (
            address.isNullOrBlank() ||
            closed ||
            role != WifiRole.GUEST ||
            _state.value.status != WifiStatus.DISCOVERING
        ) return
        val parts = message.split('|')
        if (parts.size != 3 || parts[0] != "HOST") return

        val port = parts[2].toIntOrNull() ?: return
        if (port !in 1..65535 || parts[1].isBlank()) return

        val host = WifiHost(
            serviceName = parts[1],
            address = address,
            port = port
        )
        publishDiscoveredHost(host)
    }

    private fun stopBroadcastScanner() {
        broadcastScannerJob?.cancel()
        broadcastScannerJob = null
        runCatching { broadcastScannerSocket?.close() }
        broadcastScannerSocket = null
    }

    private fun stopBroadcastResponder() {
        broadcastResponderJob?.cancel()
        broadcastResponderJob = null
        runCatching { broadcastResponderSocket?.close() }
        broadcastResponderSocket = null
    }

    private fun stopDiscovery() {
        discoveryGeneration++
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
    }

    private fun unregisterService() {
        val listener = registrationListener ?: return
        registrationListener = null
        registeredService = null
        runCatching { nsdManager.unregisterService(listener) }
    }

    private fun acquireNetworkLocks() {
        runCatching {
            if (cpuWakeLock?.isHeld != true) cpuWakeLock?.acquire()
        }
        runCatching {
            if (wifiLock?.isHeld != true) wifiLock?.acquire()
        }
        runCatching {
            if (multicastLock?.isHeld != true) multicastLock?.acquire()
        }
    }

    private fun releaseNetworkLocks() {
        runCatching {
            if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release()
        }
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
            } catch (_: Exception) {
                if (!closed) {
                    runCatching { connection?.close() }
                }
            }
        }
    }

    private suspend fun readMessages(reader: BufferedReader): String {
        var disconnectReason = "The connection closed without a reason."

        try {
            while (!closed) {
                val line = reader.readLine()
                if (line == null) {
                    disconnectReason = "The other phone closed the TCP connection (EOF)."
                    break
                }

                lastInboundAtNanos = System.nanoTime()
                when {
                    line == "PING" -> sendLine("PONG")
                    line == "PONG" -> Unit
                    line == "SYNC_REQUEST" -> _incoming.emit(WifiCommand.SyncRequest)
                    line.startsWith("SYNC|") -> {
                        val sync = parseSync(line)
                        if (sync == null) {
                            disconnectReason = "Received an invalid game-state sync message."
                            break
                        }
                        _incoming.emit(sync)
                    }
                    line == "RESTART" -> _incoming.emit(WifiCommand.Restart)
                    line == "DRAW" -> _incoming.emit(WifiCommand.DrawClaim)
                    line == "CLOSE" -> {
                        disconnectReason = "The other player closed the game session."
                        break
                    }
                    line.startsWith("MOVE|") -> {
                        val move = parseMove(line)
                        if (move == null) {
                            disconnectReason = "Received an invalid chess move message."
                            break
                        }
                        _incoming.emit(WifiCommand.Move(move))
                    }
                    else -> {
                        disconnectReason = "Received an unknown network message."
                        break
                    }
                }
            }
        } catch (error: Exception) {
            if (!closed) {
                disconnectReason =
                    "${error::class.java.simpleName}: ${error.message ?: "socket read failed"}"
            }
        } finally {
            heartbeatJob?.cancel()
            heartbeatJob = null
        }

        return disconnectReason
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = ioScope.launch {
            while (!closed) {
                delay(10_000)
                if (closed) break

                val lastInbound = lastInboundAtNanos
                val silentForMillis = if (lastInbound == 0L) {
                    Long.MAX_VALUE
                } else {
                    (System.nanoTime() - lastInbound) / 1_000_000L
                }

                // Allow for Android hotspot scheduling and temporary radio pauses.
                if (silentForMillis > 60_000L) {
                    runCatching { connection?.close() }
                    break
                }

                // A single heartbeat direction reduces unnecessary traffic and
                // makes the host the connection-health authority.
                if (role == WifiRole.HOST) {
                    sendLine("PING")
                }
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
        stopBroadcastScanner()
        stopBroadcastResponder()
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

    private fun parseSync(line: String): WifiCommand.Sync? {
        val fields = line.split('|', limit = 5)
        if (fields.size != 5) return null

        val whiteMillis = fields[1].toLongOrNull()?.coerceAtLeast(0L) ?: return null
        val blackMillis = fields[2].toLongOrNull()?.coerceAtLeast(0L) ?: return null
        val activeColor = runCatching {
            PieceColor.valueOf(fields[3])
        }.getOrNull() ?: return null

        val moves = mutableListOf<ChessMove>()
        if (fields[4].isNotBlank()) {
            for (encodedMove in fields[4].split(';')) {
                val values = encodedMove.split(',')
                if (values.size != 5) return null

                val fromRow = values[0].toIntOrNull() ?: return null
                val fromCol = values[1].toIntOrNull() ?: return null
                val toRow = values[2].toIntOrNull() ?: return null
                val toCol = values[3].toIntOrNull() ?: return null
                if (
                    fromRow !in 0..7 || fromCol !in 0..7 ||
                    toRow !in 0..7 || toCol !in 0..7
                ) return null

                val promotion = if (values[4] == "-") {
                    null
                } else {
                    runCatching { PieceType.valueOf(values[4]) }.getOrNull()
                        ?: return null
                }

                moves.add(
                    ChessMove(fromRow, fromCol, toRow, toCol, promotion)
                )
            }
        }

        return WifiCommand.Sync(
            moves = moves,
            whiteMillis = whiteMillis,
            blackMillis = blackMillis,
            activeColor = activeColor
        )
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
