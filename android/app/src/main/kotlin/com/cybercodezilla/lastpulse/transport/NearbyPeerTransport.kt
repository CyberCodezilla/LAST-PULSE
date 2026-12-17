package com.cybercodezilla.lastpulse.transport

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.cybercodezilla.lastpulse.domain.Limits
import com.cybercodezilla.lastpulse.protocol.EnvelopeCodec
import com.cybercodezilla.lastpulse.protocol.PeerFrame
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Google Play services Nearby Connections adapter using P2P_POINT_TO_POINT (§11.1).
 * Never auto-accepts connections; always surfaces authenticationDigits for human comparison.
 */
class NearbyPeerTransport(
    private val context: Context
) : PeerTransport {
    private val client: ConnectionsClient by lazy { Nearby.getConnectionsClient(context) }

    private val _availability = MutableStateFlow(computeAvailability())
    override val availability: StateFlow<TransportAvailability> = _availability.asStateFlow()

    private val _connectedEndpoints = MutableStateFlow<Set<String>>(emptySet())
    override val connectedEndpoints: StateFlow<Set<String>> = _connectedEndpoints.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: Flow<TransportEvent> = _events.asSharedFlow()

    private val pendingVerifications = mutableMapOf<String, PendingPeerVerification>()
    private val endpointAliases = mutableMapOf<String, String>()
    private var localOpaqueAlias: String = "LP-Node"

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type != Payload.Type.BYTES) {
                _events.tryEmit(TransportEvent.Error("Rejected non-BYTES Nearby payload"))
                return
            }
            val bytes = payload.asBytes() ?: return
            if (bytes.size > Limits.PEER_FRAME_MAX_BYTES) {
                _events.tryEmit(TransportEvent.Error("Rejected oversized peer frame (${bytes.size}B)"))
                return
            }
            runCatching { EnvelopeCodec.decodeFrame(bytes) }
                .onSuccess { frame ->
                    _events.tryEmit(TransportEvent.FrameReceived(endpointId, frame))
                }
                .onFailure { err ->
                    _events.tryEmit(TransportEvent.Error("Malformed peer frame: ${err.message}"))
                }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // Transport success never counts as durable commit; durable commit emits signed RECEIPT.
        }
    }

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            if (pendingVerifications.size >= Limits.PENDING_PAIRING_MAX) {
                client.rejectConnection(endpointId)
                _events.tryEmit(TransportEvent.Error("Pending pairing limit reached; rejected extra peer"))
                return
            }
            endpointAliases[endpointId] = info.endpointName
            val pending = PendingPeerVerification(
                endpointId = endpointId,
                opaqueAdvertAlias = info.endpointName,
                authenticationDigits = info.authenticationDigits,
                isIncoming = info.isIncomingConnection
            )
            pendingVerifications[endpointId] = pending
            _events.tryEmit(TransportEvent.VerificationRequired(pending))
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            pendingVerifications.remove(endpointId)
            when (result.status.statusCode) {
                ConnectionsStatusCodes.STATUS_OK -> {
                    _connectedEndpoints.value = _connectedEndpoints.value + endpointId
                    val alias = endpointAliases[endpointId] ?: endpointId
                    _events.tryEmit(TransportEvent.Connected(endpointId, alias))
                }
                else -> {
                    _events.tryEmit(
                        TransportEvent.Disconnected(
                            endpointId,
                            "Connection status ${result.status.statusCode}"
                        )
                    )
                }
            }
        }

        override fun onDisconnected(endpointId: String) {
            pendingVerifications.remove(endpointId)
            _connectedEndpoints.value = _connectedEndpoints.value - endpointId
            _events.tryEmit(TransportEvent.Disconnected(endpointId, "Peer disconnected"))
        }
    }

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != SERVICE_ID) return
            if (pendingVerifications.size >= Limits.PENDING_PAIRING_MAX) return
            endpointAliases[endpointId] = info.endpointName
            client.requestConnection(localOpaqueAlias, endpointId, lifecycleCallback)
                .addOnFailureListener { err ->
                    _events.tryEmit(TransportEvent.Error("Connection request failed: ${err.message}"))
                }
        }

        override fun onEndpointLost(endpointId: String) {
            endpointAliases.remove(endpointId)
        }
    }

    override fun refreshAvailability() {
        _availability.value = computeAvailability()
    }

    override fun startHosting(opaqueAlias: String) {
        refreshAvailability()
        if (_availability.value != TransportAvailability.READY) return
        localOpaqueAlias = opaqueAlias
        val options = AdvertisingOptions.Builder()
            .setStrategy(Strategy.P2P_POINT_TO_POINT)
            .build()
        client.startAdvertising(opaqueAlias, SERVICE_ID, lifecycleCallback, options)
            .addOnFailureListener { err ->
                _events.tryEmit(TransportEvent.Error("Advertising failed: ${err.message}"))
            }
    }

    override fun startDiscovery(opaqueAlias: String) {
        refreshAvailability()
        if (_availability.value != TransportAvailability.READY) return
        localOpaqueAlias = opaqueAlias
        val options = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_POINT_TO_POINT)
            .build()
        client.startDiscovery(SERVICE_ID, discoveryCallback, options)
            .addOnFailureListener { err ->
                _events.tryEmit(TransportEvent.Error("Discovery failed: ${err.message}"))
            }
    }

    override fun acceptVerification(endpointId: String) {
        client.acceptConnection(endpointId, payloadCallback)
            .addOnFailureListener { err ->
                _events.tryEmit(TransportEvent.Error("Accept connection failed: ${err.message}"))
            }
    }

    override fun rejectVerification(endpointId: String) {
        pendingVerifications.remove(endpointId)
        client.rejectConnection(endpointId)
    }

    override suspend fun sendFrame(endpointId: String, frame: PeerFrame): Boolean {
        if (endpointId !in _connectedEndpoints.value) return false
        val encoded = EnvelopeCodec.encodeFrame(frame)
        return suspendCancellableCoroutine { cont ->
            client.sendPayload(endpointId, Payload.fromBytes(encoded))
                .addOnSuccessListener { if (cont.isActive) cont.resume(true) }
                .addOnFailureListener { if (cont.isActive) cont.resume(false) }
        }
    }

    override fun disconnect(endpointId: String) {
        client.disconnectFromEndpoint(endpointId)
        _connectedEndpoints.value = _connectedEndpoints.value - endpointId
    }

    override fun stopAll() {
        runCatching {
            client.stopAdvertising()
            client.stopDiscovery()
            client.stopAllEndpoints()
        }
        pendingVerifications.clear()
        _connectedEndpoints.value = emptySet()
    }

    private fun computeAvailability(): TransportAvailability {
        val gms = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        if (gms != ConnectionResult.SUCCESS) {
            return TransportAvailability.UNAVAILABLE_NO_GMS
        }
        val missing = requiredPermissions().any { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
        return if (missing) TransportAvailability.PERMISSION_REQUIRED else TransportAvailability.READY
    }

    companion object {
        const val SERVICE_ID = "com.cybercodezilla.lastpulse.p2p.v1"

        fun requiredPermissions(): List<String> {
            val perms = mutableListOf<String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                perms += Manifest.permission.BLUETOOTH_ADVERTISE
                perms += Manifest.permission.BLUETOOTH_CONNECT
                perms += Manifest.permission.BLUETOOTH_SCAN
            } else {
                perms += Manifest.permission.BLUETOOTH
                perms += Manifest.permission.BLUETOOTH_ADMIN
                perms += Manifest.permission.ACCESS_FINE_LOCATION
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms += Manifest.permission.NEARBY_WIFI_DEVICES
            } else if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                perms += Manifest.permission.ACCESS_FINE_LOCATION
            }
            return perms.distinct()
        }
    }
}
