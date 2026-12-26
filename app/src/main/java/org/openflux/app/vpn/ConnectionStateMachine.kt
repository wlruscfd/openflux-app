package org.openflux.app.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SessionMode { VPN, SOCKS5 }

enum class ConnectionPhase {
    Idle,
    PermissionRequired,
    Connecting,
    Establishing,
    Connected,
    Recovering,
    Stopping,
    Error,
}

enum class AttemptOrigin { User, Tile, ModeSwitch, NetworkRecovery, ProcessRestart, Balancer }

enum class StopReason { User, PermissionRevoked, ModeSwitch, ProfileChange, Error }

data class TrafficCounters(
    val bytesSent: Long = 0,
    val bytesReceived: Long = 0,
)

data class ConnectionSnapshot(
    val phase: ConnectionPhase = ConnectionPhase.Idle,
    val mode: SessionMode? = null,
    val profileId: String? = null,
    val attemptId: Long = 0L,
    val origin: AttemptOrigin? = null,
    val interfaceReady: Boolean = false,
    val channelReady: Boolean = false,
    val recovering: Boolean = false,
    val hadConnected: Boolean = false,
    val connectivityOk: Boolean? = null,
    val stats: TrafficCounters = TrafficCounters(),
    val lastRetryDetail: String? = null,
    val captchaDocUrl: String? = null,
    val captchaPending: Boolean = false,
    val error: String? = null,
    val stopReason: StopReason? = null,
) {
    val isActive: Boolean
        get() = when (phase) {
            ConnectionPhase.PermissionRequired,
            ConnectionPhase.Connecting,
            ConnectionPhase.Establishing,
            ConnectionPhase.Connected,
            ConnectionPhase.Recovering,
            ConnectionPhase.Stopping,
            -> true
            ConnectionPhase.Idle,
            ConnectionPhase.Error,
            -> false
        }

    val isStoppable: Boolean
        get() = when (phase) {
            ConnectionPhase.PermissionRequired,
            ConnectionPhase.Connecting,
            ConnectionPhase.Establishing,
            ConnectionPhase.Connected,
            ConnectionPhase.Recovering,
            -> true
            else -> false
        }

    val isConnected: Boolean get() = phase == ConnectionPhase.Connected

    val isRecovering: Boolean get() = phase == ConnectionPhase.Recovering

    val isStopping: Boolean get() = phase == ConnectionPhase.Stopping
}

data class AttemptToken(
    val id: Long,
    val mode: SessionMode,
    val profileId: String,
)

data class StopHandle(
    val attemptId: Long,
    val mode: SessionMode?,
    val reason: StopReason,
)

class ConnectionStateMachine {
    private val lock = Any()
    private val _state = MutableStateFlow(ConnectionSnapshot())
    val state: StateFlow<ConnectionSnapshot> = _state.asStateFlow()

    private var nextAttemptId = 0L
    private var activeAttemptId = 0L
    private var pendingCaptchaUrl: String? = null
    private var suppressedCaptchaUrl: String? = null

    fun beginAttempt(
        mode: SessionMode,
        profileId: String,
        origin: AttemptOrigin = AttemptOrigin.User,
        recovering: Boolean = false,
    ): AttemptToken = synchronized(lock) {
        nextAttemptId += 1
        activeAttemptId = nextAttemptId
        pendingCaptchaUrl = null
        suppressedCaptchaUrl = null
        val snapshot = ConnectionSnapshot(
            phase = if (recovering) ConnectionPhase.Recovering else ConnectionPhase.Connecting,
            mode = mode,
            profileId = profileId,
            attemptId = nextAttemptId,
            origin = origin,
            recovering = recovering,
        )
        _state.value = snapshot
        AttemptToken(nextAttemptId, mode, profileId)
    }

    fun beginPermissionRequest(
        mode: SessionMode,
        profileId: String,
    ): AttemptToken = synchronized(lock) {
        nextAttemptId += 1
        activeAttemptId = nextAttemptId
        pendingCaptchaUrl = null
        suppressedCaptchaUrl = null
        _state.value = ConnectionSnapshot(
            phase = ConnectionPhase.PermissionRequired,
            mode = mode,
            profileId = profileId,
            attemptId = nextAttemptId,
            origin = AttemptOrigin.User,
        )
        AttemptToken(nextAttemptId, mode, profileId)
    }

    fun permissionGranted(token: AttemptToken): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        val snapshot = _state.value
        if (snapshot.phase != ConnectionPhase.PermissionRequired) return false
        _state.value = settle(snapshot.copy(phase = ConnectionPhase.Connecting))
        true
    }

    fun permissionDenied(token: AttemptToken, message: String): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        val snapshot = _state.value
        if (snapshot.phase != ConnectionPhase.PermissionRequired) return false
        activeAttemptId = 0L
        _state.value = snapshot.copy(
            phase = ConnectionPhase.Error,
            interfaceReady = false,
            channelReady = false,
            recovering = false,
            connectivityOk = null,
            captchaDocUrl = null,
            captchaPending = false,
            error = message,
            stopReason = null,
        )
        true
    }

    fun isCurrent(token: AttemptToken): Boolean = synchronized(lock) {
        isCurrentActiveLocked(token.id)
    }

    fun markInterfaceReady(token: AttemptToken): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        val snapshot = _state.value
        if (!snapshot.isStoppable) return false
        _state.value = settle(snapshot.copy(interfaceReady = true))
        true
    }

    fun beginRecovery(token: AttemptToken): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        val snapshot = _state.value
        if (!snapshot.isStoppable) return false
        _state.value = settle(
            snapshot.copy(
                recovering = true,
                channelReady = false,
                connectivityOk = null,
            ),
        )
        true
    }

    fun markInterfaceDown(token: AttemptToken): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        val snapshot = _state.value
        _state.value = settle(snapshot.copy(interfaceReady = false))
        true
    }

    fun onStatus(token: AttemptToken, status: String): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        val snapshot = _state.value
        when {
            status == "connecting" -> {
                val next = snapshot.copy(
                    channelReady = false,
                    connectivityOk = null,
                    recovering = snapshot.recovering || snapshot.hadConnected,
                )
                _state.value = settle(next)
            }
            status == "connected" -> {
                _state.value = settle(snapshot)
            }
            status == "stopped" -> {
                failLocked(token.id, "stopped")
            }
            status.startsWith("error:") -> {
                failLocked(token.id, status.removePrefix("error:"))
            }
            else -> {
                failLocked(token.id, status)
            }
        }
        true
    }

    fun onLogEvent(token: AttemptToken, code: String, detail: String): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        val snapshot = _state.value
        when (code) {
            "connecting" -> {
                val next = snapshot.copy(
                    channelReady = false,
                    connectivityOk = null,
                    recovering = snapshot.recovering || snapshot.hadConnected,
                )
                _state.value = settle(next)
            }
            "retrying" -> {
                val parts = detail.split("|", limit = 4)
                val next = snapshot.copy(
                    channelReady = false,
                    connectivityOk = null,
                    recovering = snapshot.recovering || snapshot.hadConnected,
                    lastRetryDetail = parts.getOrNull(3).orEmpty(),
                )
                _state.value = settle(next)
            }
            "connected" -> {
                pendingCaptchaUrl = null
                suppressedCaptchaUrl = null
                val next = snapshot.copy(
                    channelReady = true,
                    connectivityOk = null,
                    lastRetryDetail = null,
                    captchaDocUrl = null,
                    captchaPending = false,
                )
                _state.value = settle(next)
            }
            "captcha_required" -> {
                pendingCaptchaUrl = detail
                val next = snapshot.copy(
                    captchaPending = true,
                    captchaDocUrl = if (detail != suppressedCaptchaUrl) detail else snapshot.captchaDocUrl,
                )
                _state.value = next
            }
        }
        true
    }

    fun onStats(token: AttemptToken, bytesSent: Long, bytesReceived: Long): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        val snapshot = _state.value
        val grew = bytesReceived > snapshot.stats.bytesReceived
        var next = snapshot.copy(stats = TrafficCounters(bytesSent, bytesReceived))
        if (grew && next.interfaceReady && !next.channelReady) {
            next = next.copy(channelReady = true)
        }
        _state.value = settle(next)
        true
    }

    fun setConnectivity(token: AttemptToken, ok: Boolean?): Boolean = synchronized(lock) {
        if (!isCurrentActiveLocked(token.id)) return false
        _state.value = _state.value.copy(connectivityOk = ok)
        true
    }

    fun dismissCaptchaPrompt() = synchronized(lock) {
        val snapshot = _state.value
        if (!snapshot.isActive || snapshot.phase == ConnectionPhase.Stopping) return
        suppressedCaptchaUrl = snapshot.captchaDocUrl
        if (snapshot.captchaDocUrl != null) _state.value = snapshot.copy(captchaDocUrl = null)
    }

    fun reopenCaptchaPrompt() = synchronized(lock) {
        val snapshot = _state.value
        if (!snapshot.isActive || snapshot.phase == ConnectionPhase.Stopping) return
        val url = pendingCaptchaUrl ?: return
        suppressedCaptchaUrl = null
        _state.value = snapshot.copy(captchaDocUrl = url)
    }

    fun captchaSolved() = synchronized(lock) {
        val snapshot = _state.value
        if (!snapshot.isActive || snapshot.phase == ConnectionPhase.Stopping) return
        suppressedCaptchaUrl = snapshot.captchaDocUrl
        if (snapshot.captchaDocUrl != null) _state.value = snapshot.copy(captchaDocUrl = null)
    }

    fun requestStop(reason: StopReason = StopReason.User): StopHandle? = synchronized(lock) {
        val snapshot = _state.value
        if (snapshot.phase == ConnectionPhase.Stopping) {
            return StopHandle(snapshot.attemptId, snapshot.mode, snapshot.stopReason ?: reason)
        }
        if (!snapshot.isStoppable || snapshot.attemptId == 0L) return null
        activeAttemptId = 0L
        pendingCaptchaUrl = null
        suppressedCaptchaUrl = null
        _state.value = snapshot.copy(
            phase = ConnectionPhase.Stopping,
            interfaceReady = false,
            channelReady = false,
            recovering = false,
            connectivityOk = null,
            lastRetryDetail = null,
            captchaDocUrl = null,
            captchaPending = false,
            error = null,
            stopReason = reason,
        )
        StopHandle(snapshot.attemptId, snapshot.mode, reason)
    }

    fun finishStop(handle: StopHandle): Boolean = synchronized(lock) {
        val snapshot = _state.value
        if (snapshot.phase != ConnectionPhase.Stopping) return false
        if (snapshot.attemptId != handle.attemptId) return false
        activeAttemptId = 0L
        pendingCaptchaUrl = null
        suppressedCaptchaUrl = null
        _state.value = ConnectionSnapshot()
        true
    }

    fun fail(token: AttemptToken, message: String): Boolean = synchronized(lock) {
        failLocked(token.id, message)
    }

    fun clearError() = synchronized(lock) {
        if (_state.value.phase == ConnectionPhase.Error) {
            _state.value = ConnectionSnapshot()
        }
    }

    private fun failLocked(attemptId: Long, message: String): Boolean {
        val snapshot = _state.value
        if (attemptId == activeAttemptId) {
            activeAttemptId = 0L
            pendingCaptchaUrl = null
            suppressedCaptchaUrl = null
            _state.value = snapshot.copy(
                phase = ConnectionPhase.Error,
                interfaceReady = false,
                channelReady = false,
                recovering = false,
                connectivityOk = null,
                captchaDocUrl = null,
                captchaPending = false,
                error = message,
                stopReason = null,
            )
            return true
        }
        if (activeAttemptId == 0L && snapshot.phase == ConnectionPhase.Error && snapshot.attemptId == attemptId) {
            if (message.isNotBlank() && snapshot.error.isNullOrBlank()) {
                _state.value = snapshot.copy(error = message)
            }
            return true
        }
        return false
    }

    private fun isCurrentActiveLocked(attemptId: Long): Boolean =
        activeAttemptId != 0L && attemptId == activeAttemptId

    private fun settle(snapshot: ConnectionSnapshot): ConnectionSnapshot {
        if (snapshot.interfaceReady && snapshot.channelReady) {
            return snapshot.copy(
                phase = ConnectionPhase.Connected,
                recovering = false,
                hadConnected = true,
            )
        }
        val phase = when {
            snapshot.recovering -> ConnectionPhase.Recovering
            snapshot.interfaceReady -> ConnectionPhase.Establishing
            else -> ConnectionPhase.Connecting
        }
        return snapshot.copy(phase = phase)
    }
}
