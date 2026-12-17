package com.cybercodezilla.lastpulse.transport

import com.cybercodezilla.lastpulse.protocol.PeerFrame
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TransportAvailability {
    READY,
    PERMISSION_REQUIRED,
    UNAVAILABLE_NO_GMS,
    RADIO_DISABLED
}

data class PendingPeerVerification(
    val endpointId: String,
    val opaqueAdvertAlias: String,
    val authenticationDigits: String,
    val isIncoming: Boolean
)

sealed class TransportEvent {
    data class VerificationRequired(val pending: PendingPeerVerification) : TransportEvent()
    data class Connected(val endpointId: String, val opaqueAlias: String) : TransportEvent()
    data class FrameReceived(val endpointId: String, val frame: PeerFrame) : TransportEvent()
    data class Disconnected(val endpointId: String, val reason: String) : TransportEvent()
    data class Error(val message: String) : TransportEvent()
}

interface PeerTransport {
    val availability: StateFlow<TransportAvailability>
    val connectedEndpoints: StateFlow<Set<String>>
    val events: Flow<TransportEvent>

    fun refreshAvailability()
    fun startHosting(opaqueAlias: String)
    fun startDiscovery(opaqueAlias: String)
    fun acceptVerification(endpointId: String)
    fun rejectVerification(endpointId: String)
    suspend fun sendFrame(endpointId: String, frame: PeerFrame): Boolean
    fun disconnect(endpointId: String)
    fun stopAll()
}

/**
 * Deterministic in-process paired transport for scripted fault-injection tests (drop, duplicate,
 * delay, reorder, partition) without requiring physical Nearby radios.
 */
class FakePeerTransport(
    val nodeLabel: String
) : PeerTransport {
    private val _availability = MutableStateFlow(TransportAvailability.READY)
    override val availability: StateFlow<TransportAvailability> = _availability.asStateFlow()

    private val _connectedEndpoints = MutableStateFlow<Set<String>>(emptySet())
    override val connectedEndpoints: StateFlow<Set<String>> = _connectedEndpoints.asStateFlow()

    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: Flow<TransportEvent> = _events.asSharedFlow()

    var peerLink: FakePeerTransport? = null
    var dropNextSend: Boolean = false
    var dropAllSends: Boolean = false
    var lastDigits: String = "4821"
    var onSendIntercept: ((PeerFrame) -> List<PeerFrame>)? = null

    override fun refreshAvailability() {}

    override fun startHosting(opaqueAlias: String) {}

    override fun startDiscovery(opaqueAlias: String) {}

    fun simulateIncomingPair(remote: FakePeerTransport, digits: String = "4821") {
        peerLink = remote
        remote.peerLink = this
        lastDigits = digits
        remote.lastDigits = digits
        _events.tryEmit(
            TransportEvent.VerificationRequired(
                PendingPeerVerification(remote.nodeLabel, remote.nodeLabel, digits, isIncoming = true)
            )
        )
        remote._events.tryEmit(
            TransportEvent.VerificationRequired(
                PendingPeerVerification(nodeLabel, nodeLabel, digits, isIncoming = false)
            )
        )
    }

    override fun acceptVerification(endpointId: String) {
        _connectedEndpoints.value = _connectedEndpoints.value + endpointId
        _events.tryEmit(TransportEvent.Connected(endpointId, endpointId))
    }

    override fun rejectVerification(endpointId: String) {
        _connectedEndpoints.value = _connectedEndpoints.value - endpointId
        _events.tryEmit(TransportEvent.Disconnected(endpointId, "User declined"))
    }

    override suspend fun sendFrame(endpointId: String, frame: PeerFrame): Boolean {
        val target = peerLink ?: return false
        if (endpointId !in _connectedEndpoints.value) return false
        if (dropAllSends) return false
        if (dropNextSend) {
            dropNextSend = false
            return true // Simulate radio drop after send call
        }
        val framesToDeliver = onSendIntercept?.invoke(frame) ?: listOf(frame)
        framesToDeliver.forEach { f ->
            target._events.emit(TransportEvent.FrameReceived(nodeLabel, f))
        }
        return true
    }

    override fun disconnect(endpointId: String) {
        _connectedEndpoints.value = _connectedEndpoints.value - endpointId
        _events.tryEmit(TransportEvent.Disconnected(endpointId, "Disconnected"))
        peerLink?.let { remote ->
            remote._connectedEndpoints.value = remote._connectedEndpoints.value - nodeLabel
            remote._events.tryEmit(TransportEvent.Disconnected(nodeLabel, "Peer disconnected"))
        }
    }

    override fun stopAll() {
        _connectedEndpoints.value.toList().forEach { disconnect(it) }
    }
}
