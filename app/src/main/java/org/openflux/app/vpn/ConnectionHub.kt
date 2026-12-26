package org.openflux.app.vpn

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import mobile.Mobile

object ConnectionHub {
    val machine = ConnectionStateMachine()
    val state: StateFlow<ConnectionSnapshot> get() = machine.state
    val logs = ConnectionLogStore()
    val startMutex = Mutex()
    val gate = SerializedTunnelGate(
        stopVpn = { runCatching { Mobile.stopTunnel() } },
        stopSocks5 = { runCatching { Mobile.stopSocks5Proxy() } },
    )

    fun callback(token: AttemptToken): AttemptCallback = AttemptCallback(machine, logs, token)

    fun currentToken(): AttemptToken? {
        val snapshot = machine.state.value
        val mode = snapshot.mode ?: return null
        val profileId = snapshot.profileId ?: return null
        if (snapshot.attemptId == 0L || !snapshot.isActive) return null
        return AttemptToken(snapshot.attemptId, mode, profileId)
    }

    fun liveAttempt(mode: SessionMode): AttemptToken? {
        val snapshot = machine.state.value
        if (snapshot.mode != mode || snapshot.attemptId <= 0L) return null
        val profileId = snapshot.profileId ?: return null
        return when (snapshot.phase) {
            ConnectionPhase.Connecting,
            ConnectionPhase.Establishing,
            ConnectionPhase.Connected,
            ConnectionPhase.Recovering,
            -> AttemptToken(snapshot.attemptId, mode, profileId)
            else -> null
        }
    }
}
