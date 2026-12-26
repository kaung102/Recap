package com.example

import com.example.tts.EdgeTtsClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeTtsClientTest {

    @Test
    fun computeWindowsTicksRounded300s_exactIntegerMathAndFiveMinuteBucketing() {
        val t1 = 1_766_700_005.9
        val t2 = 1_766_700_299.9
        val t3 = 1_766_700_300.1

        val ticks1 = EdgeTtsClient.computeWindowsTicksRounded300s(t1)
        val ticks2 = EdgeTtsClient.computeWindowsTicksRounded300s(t2)
        val ticks3 = EdgeTtsClient.computeWindowsTicksRounded300s(t3)

        assertEquals(ticks1, ticks2)
        assertEquals(3_000_000_000L, ticks3 - ticks1)
        assertEquals(0L, ticks1 % 3_000_000_000L)
    }

    @Test
    fun generateSecMsGec_produces64CharUppercaseHexAndMatchesFromTicks() {
        val unix = 1_766_700_123.4
        val ticks = EdgeTtsClient.computeWindowsTicksRounded300s(unix)
        val tokenA = EdgeTtsClient.generateSecMsGec(unix)
        val tokenB = EdgeTtsClient.generateSecMsGecFromTicks(ticks)

        assertEquals(tokenA, tokenB)
        assertEquals(64, tokenA.length)
        assertTrue(tokenA.matches(Regex("^[0-9A-F]{64}$")))
    }

    @Test
    fun handshakeProfiles_coverBingAndMsEdgeServicesWithV1AndV2() {
        val profiles = EdgeTtsClient.HANDSHAKE_PROFILES
        assertTrue(profiles.any { it.wssBaseUrl == EdgeTtsClient.WSS_BASE_URL && !it.isV2 })
        assertTrue(profiles.any { it.wssBaseUrl == EdgeTtsClient.WSS_BASE_URL && it.isV2 && it.secMsGecVersion.startsWith("2-") })
        assertTrue(profiles.any { it.wssBaseUrl == EdgeTtsClient.WSS_MS_EDGE_SERVICES_URL && it.useApimKeyParam && !it.isV2 })
        assertTrue(profiles.any { it.wssBaseUrl == EdgeTtsClient.WSS_MS_EDGE_SERVICES_URL && it.useApimKeyParam && it.isV2 })
        assertTrue(profiles.all { it.userAgent.contains("Edg/${it.majorVersion}.0.0.0") })
    }
}
