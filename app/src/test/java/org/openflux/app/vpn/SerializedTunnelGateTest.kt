package org.openflux.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SerializedTunnelGateTest {
    @Test
    fun startingNewAttemptReleasesPreviousOwnerBeforeNativeStart() {
        val events = mutableListOf<String>()
        val gate = SerializedTunnelGate(
            stopVpn = { events += "stop-vpn" },
            stopSocks5 = { events += "stop-socks" },
        )
        val first = AttemptToken(1, SessionMode.VPN, "a")
        val second = AttemptToken(2, SessionMode.SOCKS5, "b")

        assertTrue(gate.start(first, isCurrent = { true }, startAction = { events += "start-vpn" }))
        assertEquals(1L, gate.ownerId())
        assertTrue(gate.start(second, isCurrent = { true }, startAction = { events += "start-socks" }))
        assertEquals(2L, gate.ownerId())
        assertEquals(listOf("start-vpn", "stop-vpn", "start-socks"), events)
    }

    @Test
    fun staleCleanupCannotStopNewOwner() {
        val events = mutableListOf<String>()
        val gate = SerializedTunnelGate(
            stopVpn = { events += "stop-vpn" },
            stopSocks5 = { events += "stop-socks" },
        )
        val first = AttemptToken(1, SessionMode.VPN, "a")
        val second = AttemptToken(2, SessionMode.VPN, "b")

        gate.start(first, { true }) { events += "start-vpn-1" }
        gate.start(second, { true }) { events += "start-vpn-2" }
        assertFalse(gate.stopOwned(first.id, first.mode))
        assertEquals(2L, gate.ownerId())
        assertEquals(listOf("start-vpn-1", "stop-vpn", "start-vpn-2"), events)

        assertTrue(gate.stopOwned(second.id, second.mode))
        assertEquals(listOf("start-vpn-1", "stop-vpn", "start-vpn-2", "stop-vpn"), events)
        assertEquals(null, gate.ownerId())
    }

    @Test
    fun startThatBecomesStaleDuringNativeCallIsStoppedImmediately() {
        val events = mutableListOf<String>()
        val gate = SerializedTunnelGate(
            stopVpn = { events += "stop-vpn" },
            stopSocks5 = { events += "stop-socks" },
        )
        val first = AttemptToken(1, SessionMode.VPN, "a")
        var current = true
        val started = gate.start(first, isCurrent = { current }) {
            events += "start-vpn"
            current = false
        }
        assertFalse(started)
        assertEquals(null, gate.ownerId())
        assertEquals(listOf("start-vpn", "stop-vpn"), events)
    }

    @Test
    fun failedStartReleasesNativeAndRethrows() {
        val events = mutableListOf<String>()
        val gate = SerializedTunnelGate(
            stopVpn = { events += "stop-vpn" },
            stopSocks5 = { events += "stop-socks" },
        )
        val token = AttemptToken(1, SessionMode.SOCKS5, "a")
        var thrown = false
        try {
            gate.start(token, isCurrent = { true }) {
                events += "start-socks"
                throw IllegalStateException("boom")
            }
        } catch (e: IllegalStateException) {
            thrown = e.message == "boom"
        }
        assertTrue(thrown)
        assertEquals(null, gate.ownerId())
        assertEquals(listOf("start-socks", "stop-socks"), events)
    }
}
