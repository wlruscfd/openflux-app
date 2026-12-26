package org.openflux.app.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import org.openflux.app.OpenFluxApplication

object ConnectionCommands {
    const val EXTRA_ATTEMPT_ID = "org.openflux.app.extra.ATTEMPT_ID"
    const val EXTRA_STOP_REASON = "org.openflux.app.extra.STOP_REASON"

    fun startVpnNow(
        context: Context,
        profileId: String,
        origin: AttemptOrigin = AttemptOrigin.User,
    ): AttemptToken {
        val old = ConnectionHub.state.value
        val token = ConnectionHub.machine.beginAttempt(SessionMode.VPN, profileId, origin)
        stopPrevious(context, old, SessionMode.VPN)
        sendStartVpn(context, token)
        return token
    }

    fun beginVpnPermission(
        context: Context,
        profileId: String,
    ): AttemptToken {
        val old = ConnectionHub.state.value
        val token = ConnectionHub.machine.beginPermissionRequest(SessionMode.VPN, profileId)
        stopPrevious(context, old, SessionMode.VPN)
        return token
    }

    fun grantVpnPermission(context: Context, token: AttemptToken): Boolean {
        if (!ConnectionHub.machine.permissionGranted(token)) return false
        sendStartVpn(context, token)
        return true
    }

    fun denyVpnPermission(context: Context, token: AttemptToken, message: String): Boolean {
        val changed = ConnectionHub.machine.permissionDenied(token, message)
        if (changed) ConnectionPersistence(context).clearDesired()
        return changed
    }

    fun startSocks5(
        context: Context,
        profileId: String,
        origin: AttemptOrigin = AttemptOrigin.User,
    ): AttemptToken {
        val old = ConnectionHub.state.value
        val token = ConnectionHub.machine.beginAttempt(SessionMode.SOCKS5, profileId, origin)
        stopPrevious(context, old, SessionMode.SOCKS5)
        sendStartSocks5(context, token)
        return token
    }

    fun stop(
        context: Context,
        reason: StopReason = StopReason.User,
    ): Boolean {
        val handle = ConnectionHub.machine.requestStop(reason) ?: return false
        ConnectionPersistence(context).clearDesired()
        sendStop(context, handle)
        return true
    }

    fun handleStopIntent(
        context: Context,
        mode: SessionMode,
        attemptId: Long?,
        reason: StopReason,
    ): StopHandle {
        val snapshot = ConnectionHub.state.value
        val matchesCurrent = snapshot.mode == mode &&
            (attemptId == null || snapshot.attemptId == attemptId)
        if (matchesCurrent && snapshot.isStoppable) {
            val handle = ConnectionHub.machine.requestStop(reason)
            if (handle != null) {
                ConnectionPersistence(context).clearDesired()
                return handle
            }
        }
        if (matchesCurrent && snapshot.phase == ConnectionPhase.Stopping) {
            return StopHandle(snapshot.attemptId, mode, snapshot.stopReason ?: reason)
        }
        return StopHandle(attemptId ?: 0L, mode, reason)
    }

    fun sendStop(context: Context, handle: StopHandle) {
        val mode = handle.mode ?: return
        val intent = Intent(
            context,
            if (mode == SessionMode.VPN) OpenFluxVpnService::class.java else OpenFluxSocks5Service::class.java,
        ).apply {
            action = if (mode == SessionMode.VPN) OpenFluxVpnService.ACTION_DISCONNECT else OpenFluxSocks5Service.ACTION_STOP
            putExtra(EXTRA_ATTEMPT_ID, handle.attemptId)
            putExtra(EXTRA_STOP_REASON, handle.reason.name)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    suspend fun restoreDesired(context: Context, mode: SessionMode): AttemptToken? {
        val app = context.applicationContext as OpenFluxApplication
        val persistence = ConnectionPersistence(context)
        val desired = persistence.desired() ?: return null
        if (desired.mode != mode) return null
        val profile = app.profileRepository.getById(desired.profileId)
        if (profile == null || !profile.autoReconnect) {
            persistence.clearDesired()
            return null
        }
        if (ConnectionHub.state.value.isActive) return null
        return ConnectionHub.machine.beginAttempt(
            mode = mode,
            profileId = profile.id,
            origin = AttemptOrigin.ProcessRestart,
            recovering = true,
        )
    }

    private fun stopPrevious(
        context: Context,
        previous: ConnectionSnapshot,
        newMode: SessionMode,
    ) {
        val oldMode = previous.mode ?: return
        if (!previous.isActive && previous.phase != ConnectionPhase.Stopping) return
        val reason = if (oldMode == newMode) StopReason.ProfileChange else StopReason.ModeSwitch
        sendStop(context, StopHandle(previous.attemptId, oldMode, reason))
    }

    private fun sendStartVpn(context: Context, token: AttemptToken) {
        val intent = Intent(context, OpenFluxVpnService::class.java).apply {
            action = OpenFluxVpnService.ACTION_CONNECT
            putExtra(OpenFluxVpnService.EXTRA_PROFILE_ID, token.profileId)
            putExtra(EXTRA_ATTEMPT_ID, token.id)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    private fun sendStartSocks5(context: Context, token: AttemptToken) {
        val intent = Intent(context, OpenFluxSocks5Service::class.java).apply {
            action = OpenFluxSocks5Service.ACTION_START
            putExtra(OpenFluxSocks5Service.EXTRA_PROFILE_ID, token.profileId)
            putExtra(EXTRA_ATTEMPT_ID, token.id)
        }
        ContextCompat.startForegroundService(context, intent)
    }
}
