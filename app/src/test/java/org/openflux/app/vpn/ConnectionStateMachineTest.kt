package org.openflux.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionStateMachineTest {
    private val machine = ConnectionStateMachine()

    @Test
    fun interfaceAndChannelMustBothBeReadyBeforeConnected() {
        val token = machine.beginAttempt(SessionMode.VPN, "profile-a")
        assertEquals(ConnectionPhase.Connecting, machine.state.value.phase)
        assertFalse(machine.state.value.interfaceReady)

        assertTrue(machine.markInterfaceReady(token))
        assertEquals(ConnectionPhase.Establishing, machine.state.value.phase)
        assertTrue(machine.state.value.interfaceReady)
        assertFalse(machine.state.value.channelReady)

        assertTrue(machine.onLogEvent(token, "connected", "1"))
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)
        assertTrue(machine.state.value.channelReady)
        assertTrue(machine.state.value.hadConnected)
    }

    @Test
    fun channelEventBeforeInterfaceSetupDoesNotSkipInterfaceWait() {
        val token = machine.beginAttempt(SessionMode.SOCKS5, "profile-a")
        assertTrue(machine.onLogEvent(token, "connected", "1"))
        assertEquals(ConnectionPhase.Connecting, machine.state.value.phase)
        assertTrue(machine.state.value.channelReady)

        assertTrue(machine.markInterfaceReady(token))
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)
    }

    @Test
    fun staleCallbacksFromSupersededAttemptAreIgnored() {
        val first = machine.beginAttempt(SessionMode.VPN, "profile-a")
        machine.markInterfaceReady(first)
        machine.onLogEvent(first, "connected", "1")

        val second = machine.beginAttempt(SessionMode.VPN, "profile-b")
        assertFalse(machine.isCurrent(first))
        assertFalse(machine.onLogEvent(first, "connected", "1"))
        assertFalse(machine.onStats(first, 100, 500))
        assertFalse(machine.setConnectivity(first, false))
        assertFalse(machine.onStatus(first, "error:old failure"))
        assertFalse(machine.fail(first, "old failure"))

        val current = machine.state.value
        assertEquals(second.id, current.attemptId)
        assertEquals("profile-b", current.profileId)
        assertEquals(ConnectionPhase.Connecting, current.phase)
        assertFalse(current.channelReady)
        assertTrue(current.stats.bytesReceived == 0L)
        assertNull(current.error)
    }

    @Test
    fun staleStopCallbackCannotOverrideNewConnectedAttempt() {
        val first = machine.beginAttempt(SessionMode.VPN, "profile-a")
        val firstStop = machine.requestStop(StopReason.User)
        assertNotNull(firstStop)
        assertEquals(ConnectionPhase.Stopping, machine.state.value.phase)
        assertFalse(machine.onStatus(first, "stopped"))

        val second = machine.beginAttempt(SessionMode.VPN, "profile-b")
        machine.markInterfaceReady(second)
        machine.onLogEvent(second, "connected", "1")
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)

        assertFalse(machine.finishStop(firstStop!!))
        assertTrue(machine.onStatus(first, "stopped") == false)
        assertFalse(machine.fail(first, "old error"))

        val current = machine.state.value
        assertEquals(ConnectionPhase.Connected, current.phase)
        assertEquals(second.id, current.attemptId)
        assertEquals("profile-b", current.profileId)
        assertNull(current.error)
    }

    @Test
    fun stopDuringStartIgnoresLateCallbacksAndReleasesState() {
        val token = machine.beginAttempt(SessionMode.VPN, "profile-a")
        val stop = machine.requestStop(StopReason.User)
        assertNotNull(stop)
        assertEquals(ConnectionPhase.Stopping, machine.state.value.phase)
        assertFalse(machine.isCurrent(token))
        assertFalse(machine.markInterfaceReady(token))
        assertFalse(machine.onLogEvent(token, "connected", "1"))
        assertFalse(machine.onStats(token, 10, 10))
        assertFalse(machine.onStatus(token, "error:late error"))

        assertTrue(machine.finishStop(stop!!))
        assertEquals(ConnectionPhase.Idle, machine.state.value.phase)
        assertNull(machine.state.value.mode)
        assertNull(machine.state.value.profileId)
    }

    @Test
    fun stopDuringRecoveryKeepsAutoRecoveryDisabledForStoppedAttempt() {
        val token = machine.beginAttempt(SessionMode.VPN, "profile-a")
        machine.markInterfaceReady(token)
        machine.onLogEvent(token, "connected", "1")
        machine.onLogEvent(token, "retrying", "3|2|network|network lost")
        assertEquals(ConnectionPhase.Recovering, machine.state.value.phase)
        assertTrue(machine.state.value.interfaceReady)
        assertFalse(machine.state.value.channelReady)
        assertEquals("network lost", machine.state.value.lastRetryDetail)

        val stop = machine.requestStop(StopReason.User)
        assertNotNull(stop)
        assertEquals(ConnectionPhase.Stopping, machine.state.value.phase)
        assertFalse(machine.onLogEvent(token, "connected", "4"))
        assertFalse(machine.onStatus(token, "connected"))
        assertTrue(machine.finishStop(stop!!))
        assertEquals(ConnectionPhase.Idle, machine.state.value.phase)
    }

    @Test
    fun recoveryWithinSameAttemptReturnsToConnected() {
        val token = machine.beginAttempt(SessionMode.VPN, "profile-a")
        machine.markInterfaceReady(token)
        machine.onLogEvent(token, "connected", "1")
        val attemptId = machine.state.value.attemptId

        assertTrue(machine.beginRecovery(token))
        assertEquals(ConnectionPhase.Recovering, machine.state.value.phase)
        machine.onLogEvent(token, "retrying", "2|1|timeout|read timeout")
        assertEquals(ConnectionPhase.Recovering, machine.state.value.phase)
        assertEquals(attemptId, machine.state.value.attemptId)

        machine.onLogEvent(token, "connected", "3")
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)
        assertEquals(attemptId, machine.state.value.attemptId)
        assertTrue(machine.state.value.interfaceReady)
        assertTrue(machine.state.value.channelReady)
        assertTrue(machine.state.value.hadConnected)
    }

    @Test
    fun processRestartStartsInRecoveryUntilInterfaceAndChannelAreReady() {
        val token = machine.beginAttempt(
            SessionMode.VPN,
            "profile-a",
            origin = AttemptOrigin.ProcessRestart,
            recovering = true,
        )
        assertEquals(ConnectionPhase.Recovering, machine.state.value.phase)
        assertFalse(machine.state.value.interfaceReady)
        assertFalse(machine.state.value.channelReady)

        machine.markInterfaceReady(token)
        assertEquals(ConnectionPhase.Recovering, machine.state.value.phase)
        machine.onLogEvent(token, "connected", "1")
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)
    }

    @Test
    fun listenerStatusAloneStaysEstablishingUntilChannelEventAndChannelLossRecovers() {
        val token = machine.beginAttempt(SessionMode.SOCKS5, "profile-a")

        assertTrue(machine.onStatus(token, "connected"))
        assertEquals(ConnectionPhase.Connecting, machine.state.value.phase)
        assertFalse(machine.state.value.channelReady)

        assertTrue(machine.markInterfaceReady(token))
        assertEquals(ConnectionPhase.Establishing, machine.state.value.phase)
        assertFalse(machine.state.value.isConnected)
        assertFalse(machine.state.value.channelReady)

        assertTrue(machine.onLogEvent(token, "retrying", "1|1|direct_dial|direct dial failed"))
        assertEquals(ConnectionPhase.Establishing, machine.state.value.phase)
        assertFalse(machine.state.value.channelReady)

        assertTrue(machine.onLogEvent(token, "connected", "1"))
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)
        assertTrue(machine.state.value.channelReady)

        assertTrue(machine.onLogEvent(token, "retrying", "2|1|direct_closed|direct channel closed"))
        assertEquals(ConnectionPhase.Recovering, machine.state.value.phase)
        assertFalse(machine.state.value.channelReady)

        assertTrue(machine.onLogEvent(token, "connected", "2"))
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)
        assertTrue(machine.state.value.channelReady)
        assertEquals(token.id, machine.state.value.attemptId)
    }

    @Test
    fun statsGrowthMarksChannelReadyOnlyForCurrentAttempt() {
        val token = machine.beginAttempt(SessionMode.VPN, "profile-a")
        machine.onStatus(token, "connected")
        machine.markInterfaceReady(token)
        assertEquals(ConnectionPhase.Establishing, machine.state.value.phase)

        machine.onStats(token, 400, 0)
        assertEquals(ConnectionPhase.Establishing, machine.state.value.phase)
        machine.onStats(token, 500, 128)
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)
        assertTrue(machine.state.value.channelReady)
    }

    @Test
    fun permissionRequestDenialInvalidatesLateGrant() {
        val token = machine.beginPermissionRequest(SessionMode.VPN, "profile-a")
        assertEquals(ConnectionPhase.PermissionRequired, machine.state.value.phase)
        assertTrue(machine.permissionDenied(token, "VPN permission denied"))
        assertEquals(ConnectionPhase.Error, machine.state.value.phase)
        assertFalse(machine.permissionGranted(token))
        assertFalse(machine.isCurrent(token))

        val next = machine.beginAttempt(SessionMode.VPN, "profile-a")
        assertFalse(machine.permissionGranted(token))
        assertTrue(machine.isCurrent(next))
        assertEquals(ConnectionPhase.Connecting, machine.state.value.phase)
    }

    @Test
    fun permissionGrantMovesPendingRequestToConnecting() {
        val token = machine.beginPermissionRequest(SessionMode.VPN, "profile-a")
        assertTrue(machine.permissionGranted(token))
        assertEquals(ConnectionPhase.Connecting, machine.state.value.phase)
        assertTrue(machine.isCurrent(token))
    }

    @Test
    fun revokeStartFailureLeavesErrorAndBlocksLateCallbacks() {
        val token = machine.beginAttempt(SessionMode.VPN, "profile-a")
        machine.markInterfaceReady(token)
        assertTrue(machine.fail(token, "VPN permission revoked"))
        val snapshot = machine.state.value
        assertEquals(ConnectionPhase.Error, snapshot.phase)
        assertEquals("VPN permission revoked", snapshot.error)
        assertFalse(snapshot.interfaceReady)
        assertFalse(snapshot.channelReady)
        assertFalse(machine.markInterfaceReady(token))
        assertFalse(machine.onLogEvent(token, "connected", "1"))
    }

    @Test
    fun stopAfterErrorAndNewAttemptWorkCleanly() {
        val first = machine.beginAttempt(SessionMode.SOCKS5, "profile-a")
        machine.fail(first, "bad url")
        assertNull(machine.requestStop(StopReason.User))
        assertEquals(ConnectionPhase.Error, machine.state.value.phase)
        machine.clearError()
        assertEquals(ConnectionPhase.Idle, machine.state.value.phase)

        val second = machine.beginAttempt(SessionMode.SOCKS5, "profile-b")
        machine.markInterfaceReady(second)
        machine.onLogEvent(second, "connected", "1")
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)
        val stop = machine.requestStop(StopReason.ModeSwitch)
        assertEquals(StopReason.ModeSwitch, stop?.reason)
        assertTrue(machine.finishStop(stop!!))
        assertEquals(ConnectionPhase.Idle, machine.state.value.phase)
    }

    @Test
    fun permissionRequestSupersedesActiveAttemptAndIgnoresOldCallbacks() {
        val first = machine.beginAttempt(SessionMode.VPN, "profile-a")
        machine.markInterfaceReady(first)
        machine.onLogEvent(first, "connected", "1")
        assertEquals(ConnectionPhase.Connected, machine.state.value.phase)

        val permission = machine.beginPermissionRequest(SessionMode.VPN, "profile-b")
        assertEquals(ConnectionPhase.PermissionRequired, machine.state.value.phase)
        assertEquals(permission.id, machine.state.value.attemptId)
        assertFalse(machine.isCurrent(first))
        assertFalse(machine.beginRecovery(first))
        assertFalse(machine.onLogEvent(first, "connected", "2"))
        assertFalse(machine.onStatus(first, "stopped"))
        assertFalse(machine.finishStop(StopHandle(first.id, SessionMode.VPN, StopReason.ProfileChange)))
        assertEquals(ConnectionPhase.PermissionRequired, machine.state.value.phase)

        assertTrue(machine.permissionGranted(permission))
        assertEquals(ConnectionPhase.Connecting, machine.state.value.phase)
    }

    @Test
    fun stopDuringPermissionRequestBlocksLateGrantAndEndsIdle() {
        val token = machine.beginPermissionRequest(SessionMode.VPN, "profile-a")
        val stop = machine.requestStop(StopReason.User)
        assertNotNull(stop)
        assertEquals(ConnectionPhase.Stopping, machine.state.value.phase)
        val repeated = machine.requestStop(StopReason.User)
        assertEquals(stop!!.attemptId, repeated?.attemptId)
        assertFalse(machine.permissionGranted(token))
        assertFalse(machine.permissionDenied(token, "late denial"))
        assertTrue(machine.finishStop(stop))
        assertEquals(ConnectionPhase.Idle, machine.state.value.phase)
    }

    @Test
    fun connectivityAndCaptchaStateResetOnNewAttempt() {
        val first = machine.beginAttempt(SessionMode.VPN, "profile-a")
        machine.markInterfaceReady(first)
        machine.onLogEvent(first, "connected", "1")
        machine.setConnectivity(first, false)
        machine.onLogEvent(first, "captcha_required", "https://example.test/captcha")
        assertTrue(machine.state.value.captchaPending)
        assertFalse(machine.state.value.connectivityOk!!)

        val second = machine.beginAttempt(SessionMode.SOCKS5, "profile-b")
        val snapshot = machine.state.value
        assertEquals(second.id, snapshot.attemptId)
        assertNull(snapshot.connectivityOk)
        assertFalse(snapshot.captchaPending)
        assertNull(snapshot.captchaDocUrl)
        assertFalse(snapshot.interfaceReady)
        assertFalse(snapshot.channelReady)
    }
}
