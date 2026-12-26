package org.openflux.app.vpn

class SerializedTunnelGate(
    private val stopVpn: () -> Unit,
    private val stopSocks5: () -> Unit,
) {
    private val lock = Any()
    private var owner: AttemptToken? = null

    fun start(
        token: AttemptToken,
        isCurrent: () -> Boolean,
        startAction: () -> Unit,
    ): Boolean = synchronized(lock) {
        releaseOwnerLocked()
        if (!isCurrent()) return false
        try {
            startAction()
        } catch (t: Throwable) {
            runCatching { stopFor(token.mode) }
            throw t
        }
        if (!isCurrent()) {
            runCatching { stopFor(token.mode) }
            return false
        }
        owner = token
        true
    }

    fun stopOwned(attemptId: Long, mode: SessionMode): Boolean = synchronized(lock) {
        val current = owner ?: return false
        if (current.id != attemptId || current.mode != mode) return false
        owner = null
        runCatching { stopFor(mode) }
        true
    }

    fun releaseOwner(): Boolean = synchronized(lock) {
        val current = owner ?: return false
        releaseOwnerLocked()
        true
    }

    fun ownerId(): Long? = synchronized(lock) { owner?.id }

    private fun releaseOwnerLocked() {
        val current = owner ?: return
        owner = null
        runCatching { stopFor(current.mode) }
    }

    private fun stopFor(mode: SessionMode) {
        if (mode == SessionMode.VPN) stopVpn() else stopSocks5()
    }
}
