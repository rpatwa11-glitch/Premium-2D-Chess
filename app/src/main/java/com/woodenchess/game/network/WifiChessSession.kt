package com.woodenchess.game.network

import android.content.Context
import android.os.Build
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.woodenchess.game.chess.ChessMove
import com.woodenchess.game.chess.PieceColor
import com.woodenchess.game.chess.PieceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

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
    val endpointId: String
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
        private const val SERVICE_ID = "com.woodenchess.game"
        private val STRATEGY = Strategy.P2P_POINT_TO_POINT
    }

    private val appContext = context.applicationContext
    private val client: ConnectionsClient = Nearby.getConnectionsClient(appContext)
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main.immediate)
    private val stateLock = Any()

    private val _state = MutableStateFlow(WifiSessionState())
    val state = _state.asStateFlow()

    private val incomingChannel = Channel<WifiCommand>(Channel.BUFFERED)
    val incoming = incomingChannel.receiveAsFlow()

    @Volatile
    private var closed = false

    @Volatile
    private var connectedEndpointId: String? = null

    @Volatile
    private var pendingEndpointId: String? = null

    private var restartJob: Job? = null

    private val localEndpointName: String =
        "WoodenChess-${Build.MODEL.orEmpty().filter { it.isLetterOrDigit() || it == '-' }.take(16)}"

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (closed || endpointId != connectedEndpointId) return
            if (payload.type != Payload.Type.BYTES) return

            val bytes = payload.asBytes() ?: return
            val message = bytes.toString(Charsets.UTF_8)
            handleIncomingMessage(message)
        }

        override fun onPayloadTransferUpdate(
            endpointId: String,
            update: PayloadTransferUpdate
        ) {
            // Chess commands are small BYTES payloads; no progress UI is needed.
        }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(
            endpointId: String,
            connectionInfo: ConnectionInfo
        ) {
            if (closed) {
                client.rejectConnection(endpointId)
                return
            }

            val allowed = synchronized(stateLock) {
                val alreadyConnected = connectedEndpointId
                val pending = pendingEndpointId

                when {
                    alreadyConnected != null && alreadyConnected != endpointId -> false
                    role == WifiRole.GUEST && pending != null && pending != endpointId -> false
                    else -> {
                        pendingEndpointId = endpointId
                        _state.value = _state.value.copy(
                            status = WifiStatus.CONNECTING,
                            message = "Securing connection to ${connectionInfo.endpointName}..."
                        )
                        true
                    }
                }
            }

            if (!allowed) {
                client.rejectConnection(endpointId)
                return
            }

            client.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { error ->
                    if (!closed) {
                        restartForRole(
                            "Could not accept nearby connection: ${error.message ?: "unknown error"}"
                        )
                    }
                }
        }

        override fun onConnectionResult(
            endpointId: String,
            resolution: ConnectionResolution
        ) {
            if (closed) return

            val statusCode = resolution.status.statusCode
            if (statusCode == ConnectionsStatusCodes.STATUS_OK) {
                synchronized(stateLock) {
                    connectedEndpointId = endpointId
                    pendingEndpointId = null
                    restartJob?.cancel()
                    restartJob = null
                    _state.value = WifiSessionState(
                        status = WifiStatus.CONNECTED,
                        message = if (role == WifiRole.HOST) {
                            "Opponent connected securely. You play White."
                        } else {
                            "Connected securely. You play Black."
                        }
                    )
                }

                // Stop radio-intensive discovery/advertising once the peer is connected.
                client.stopDiscovery()
                client.stopAdvertising()
            } else {
                synchronized(stateLock) {
                    if (pendingEndpointId == endpointId) pendingEndpointId = null
                }
                restartForRole("Nearby connection was not completed (code $statusCode). Retrying...")
            }
        }

        override fun onDisconnected(endpointId: String) {
            if (closed) return
            if (connectedEndpointId != endpointId && pendingEndpointId != endpointId) return

            synchronized(stateLock) {
                connectedEndpointId = null
                pendingEndpointId = null
            }
            restartForRole("Nearby connection ended. Reconnecting automatically...")
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(
            endpointId: String,
            info: DiscoveredEndpointInfo
        ) {
            if (closed || role != WifiRole.GUEST) return

            val shouldRequest = synchronized(stateLock) {
                if (
                    _state.value.status != WifiStatus.DISCOVERING ||
                    connectedEndpointId != null ||
                    pendingEndpointId != null
                ) {
                    false
                } else {
                    pendingEndpointId = endpointId
                    val peer = WifiHost(
                        serviceName = info.endpointName.ifBlank { "Nearby Android phone" },
                        endpointId = endpointId
                    )
                    _state.value = _state.value.copy(
                        status = WifiStatus.CONNECTING,
                        message = "Found ${peer.serviceName}. Connecting automatically...",
                        hosts = listOf(peer)
                    )
                    true
                }
            }

            if (!shouldRequest) return

            // Discovery stops before connecting so it cannot compete with the active transport.
            client.stopDiscovery()
            client.requestConnection(
                localEndpointName,
                endpointId,
                connectionLifecycleCallback
            ).addOnFailureListener { error ->
                if (closed) return@addOnFailureListener

                synchronized(stateLock) {
                    if (pendingEndpointId == endpointId) pendingEndpointId = null
                }
                restartForRole(
                    "Could not request the nearby connection: ${error.message ?: "unknown error"}. Searching again..."
                )
            }
        }

        override fun onEndpointLost(endpointId: String) {
            if (closed) return
            synchronized(stateLock) {
                if (pendingEndpointId == endpointId) return
                _state.value = _state.value.copy(
                    hosts = _state.value.hosts.filterNot { it.endpointId == endpointId }
                )
            }
        }
    }

    fun startHosting() {
        if (role != WifiRole.HOST || closed) return

        synchronized(stateLock) {
            connectedEndpointId = null
            pendingEndpointId = null
            _state.value = WifiSessionState(
                status = WifiStatus.STARTING,
                message = "Making this phone discoverable to nearby players..."
            )
        }

        client.stopDiscovery()
        client.stopAdvertising()

        val options = AdvertisingOptions.Builder()
            .setStrategy(STRATEGY)
            .build()

        client.startAdvertising(
            localEndpointName,
            SERVICE_ID,
            connectionLifecycleCallback,
            options
        ).addOnSuccessListener {
            if (!closed && connectedEndpointId == null) {
                _state.value = WifiSessionState(
                    status = WifiStatus.HOSTING,
                    message = "Host is discoverable. Waiting for the other player."
                )
            }
        }.addOnFailureListener { error ->
            if (!closed) {
                _state.value = WifiSessionState(
                    status = WifiStatus.ERROR,
                    message = "Nearby advertising failed: ${error.message ?: "Check Bluetooth and Nearby permissions."}"
                )
            }
        }
    }

    fun startDiscovery() {
        if (role != WifiRole.GUEST || closed) return

        synchronized(stateLock) {
            connectedEndpointId = null
            pendingEndpointId = null
            _state.value = WifiSessionState(
                status = WifiStatus.DISCOVERING,
                message = "Searching for nearby Wooden Chess players..."
            )
        }

        client.stopAdvertising()
        client.stopDiscovery()

        val options = DiscoveryOptions.Builder()
            .setStrategy(STRATEGY)
            .build()

        client.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            options
        ).addOnSuccessListener {
            if (!closed && connectedEndpointId == null && pendingEndpointId == null) {
                _state.value = _state.value.copy(
                    status = WifiStatus.DISCOVERING,
                    message = "Searching nearby devices using Bluetooth and Wi-Fi..."
                )
            }
        }.addOnFailureListener { error ->
            if (!closed) {
                _state.value = WifiSessionState(
                    status = WifiStatus.ERROR,
                    message = "Nearby discovery failed: ${error.message ?: "Allow Bluetooth and Nearby devices permissions."}"
                )
            }
        }
    }

    fun connectToHost(host: WifiHost) {
        if (closed || role != WifiRole.GUEST) return
        if (_state.value.status != WifiStatus.DISCOVERING) return

        synchronized(stateLock) {
            if (pendingEndpointId != null || connectedEndpointId != null) return
            pendingEndpointId = host.endpointId
            _state.value = _state.value.copy(
                status = WifiStatus.CONNECTING,
                message = "Connecting to ${host.serviceName}..."
            )
        }

        client.stopDiscovery()
        client.requestConnection(
            localEndpointName,
            host.endpointId,
            connectionLifecycleCallback
        ).addOnFailureListener { error ->
            if (!closed) {
                synchronized(stateLock) {
                    if (pendingEndpointId == host.endpointId) pendingEndpointId = null
                }
                restartForRole(
                    "Nearby connection request failed: ${error.message ?: "unknown error"}"
                )
            }
        }
    }

    fun sendMove(move: ChessMove) {
        val promotion = move.promotion?.name ?: "-"
        sendMessage(
            "MOVE|${move.fromRow}|${move.fromCol}|${move.toRow}|${move.toCol}|$promotion"
        )
    }

    fun sendRestart() {
        sendMessage("RESTART")
    }

    fun sendDrawClaim() {
        sendMessage("DRAW")
    }

    fun sendSyncRequest() {
        sendMessage("SYNC_REQUEST")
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
        sendMessage(
            "SYNC|$whiteMillis|$blackMillis|${activeColor.name}|$encodedMoves"
        )
    }

    fun close() {
        if (closed) return
        closed = true
        restartJob?.cancel()
        restartJob = null

        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        incomingChannel.close()

        connectedEndpointId = null
        pendingEndpointId = null
        _state.value = WifiSessionState(
            status = WifiStatus.IDLE,
            message = "Nearby session closed."
        )
        job.cancel()
    }

    private fun restartForRole(reason: String) {
        if (closed) return

        synchronized(stateLock) {
            if (restartJob?.isActive == true) return
            _state.value = WifiSessionState(
                status = if (role == WifiRole.HOST) {
                    WifiStatus.STARTING
                } else {
                    WifiStatus.DISCOVERING
                },
                message = reason
            )

            restartJob = scope.launch {
                delay(1_200)
                if (closed || connectedEndpointId != null) return@launch
                if (role == WifiRole.HOST) startHosting() else startDiscovery()
            }
        }
    }

    private fun sendMessage(message: String) {
        val endpointId = connectedEndpointId ?: return
        val payload = Payload.fromBytes(message.toByteArray(Charsets.UTF_8))

        client.sendPayload(endpointId, payload)
            .addOnFailureListener { error ->
                if (!closed && connectedEndpointId == endpointId) {
                    restartForRole(
                        "Nearby data transfer failed: ${error.message ?: "connection lost"}. Reconnecting..."
                    )
                    client.disconnectFromEndpoint(endpointId)
                }
            }
    }

    private fun handleIncomingMessage(message: String) {
        when {
            message == "RESTART" -> incomingChannel.trySend(WifiCommand.Restart)
            message == "DRAW" -> incomingChannel.trySend(WifiCommand.DrawClaim)
            message == "SYNC_REQUEST" -> incomingChannel.trySend(WifiCommand.SyncRequest)
            message.startsWith("SYNC|") -> parseSync(message)?.let {
                incomingChannel.trySend(it)
            }
            message.startsWith("MOVE|") -> parseMove(message)?.let {
                incomingChannel.trySend(WifiCommand.Move(it))
            }
        }
    }

    private fun parseSync(message: String): WifiCommand.Sync? {
        val fields = message.split('|', limit = 5)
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

                moves.add(ChessMove(fromRow, fromCol, toRow, toCol, promotion))
            }
        }

        return WifiCommand.Sync(
            moves = moves,
            whiteMillis = whiteMillis,
            blackMillis = blackMillis,
            activeColor = activeColor
        )
    }

    private fun parseMove(message: String): ChessMove? {
        val parts = message.split('|')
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
