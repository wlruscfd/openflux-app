package org.openflux.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportFallbackTest {
    @Test
    fun removedTransportNamesMapToLegacy() {
        val removed = listOf("yandex", "vyandex", "volga", "max", "oneme", "direct", "yandex_multistream", "boards")
        removed.forEach { assertEquals(it, ManualTransport.LEGACY, parseTransportName(it)) }
        assertEquals("", transportName(ManualTransport.LEGACY))
    }

    @Test
    fun emptyAndInvalidNamesFallBackToDion() {
        assertEquals(ManualTransport.DION, parseTransportName(""))
        assertEquals(ManualTransport.DION, parseTransportName("not a transport"))
        assertEquals("dion", transportName(ManualTransport.DION))
    }

    @Test
    fun knownAndDynamicNamesStillResolve() {
        assertEquals(ManualTransport.DION, parseTransportName("dion"))
        assertEquals(ManualTransport.KTALK, parseTransportName("ktalk"))
        assertEquals(ManualTransport.TELEMOST, parseTransportName("telemost"))
        assertEquals(ManualTransport.DYNAMIC, parseTransportName("my-custom-transport"))
    }

    @Test
    fun newProfileDefaultsToDion() {
        val profile = Profile(id = "", name = "", mode = ProfileMode.MANUAL)
        assertEquals(ManualTransport.DION, profile.manualTransport)
        assertTrue(profile.isReadyToConnect)
    }

    @Test
    fun legacyProfileIsNotReadyToConnect() {
        val profile = Profile(id = "", name = "", mode = ProfileMode.MANUAL, manualTransport = ManualTransport.LEGACY)
        assertFalse(profile.isReadyToConnect)
        assertTrue(profile.availableQuickFields().isEmpty())
    }
}
