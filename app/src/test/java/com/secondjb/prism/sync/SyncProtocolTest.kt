package com.secondjb.prism.sync

import com.secondjb.prism.core.sync.discovery.PrismUdpDiscoveryPacket
import com.secondjb.prism.core.sync.discovery.UdpLanDiscovery
import com.secondjb.prism.core.sync.protocol.CommandAction
import com.secondjb.prism.core.sync.protocol.SyncFrame
import com.secondjb.prism.core.sync.qr.QrPairingParser
import com.secondjb.prism.domain.model.Track
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncProtocolTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun testQrPairingUriParsing() {
        val uri = "prism://pair?host=192.168.1.42&port=9000&token=secret123&name=Studio-Desktop"
        val result = QrPairingParser.parse(uri)

        assertTrue(result.isSuccess)
        val pairing = result.getOrThrow()
        assertEquals("192.168.1.42", pairing.endpoint.host)
        assertEquals(9000, pairing.endpoint.port)
        assertEquals("secret123", pairing.endpoint.authToken)
        assertEquals("Studio-Desktop", pairing.peerName)
    }

    @Test
    fun testQrPairingColonFormatParsing() {
        val raw = "192.168.1.200:8765:987654"
        val result = QrPairingParser.parse(raw)

        assertTrue(result.isSuccess)
        val pairing = result.getOrThrow()
        assertEquals("192.168.1.200", pairing.endpoint.host)
        assertEquals(8765, pairing.endpoint.port)
        assertEquals("987654", pairing.endpoint.authToken)
    }

    @Test
    fun testHandshakeFramesSerialization() {
        val req = SyncFrame.HandshakeRequest(
            clientToken = "tok_77",
            deviceName = "Pixel 9 Pro"
        )
        val encodedReq = json.encodeToString<SyncFrame>(req)
        assertTrue(encodedReq.contains("handshake_req"))
        val decodedReq = json.decodeFromString<SyncFrame>(encodedReq)
        assertEquals(req, decodedReq)

        val resp = SyncFrame.HandshakeResponse(
            isApproved = true,
            serverDeviceName = "Prism Windows",
            sessionId = "sess_42"
        )
        val encodedResp = json.encodeToString<SyncFrame>(resp)
        assertTrue(encodedResp.contains("handshake_resp"))
        val decodedResp = json.decodeFromString<SyncFrame>(encodedResp)
        assertEquals(resp, decodedResp)
    }

    @Test
    fun testCommandAndSwapFramesSerialization() {
        val cmd = SyncFrame.PlaybackCommand(
            action = CommandAction.SEEK,
            seekPositionMs = 45000L
        )
        val encodedCmd = json.encodeToString<SyncFrame>(cmd)
        assertTrue(encodedCmd.contains("command"))
        val decodedCmd = json.decodeFromString<SyncFrame>(encodedCmd)
        assertEquals(cmd, decodedCmd)

        val swap = SyncFrame.SwapDeviceTarget(targetDeviceId = "remote_win_1")
        val encodedSwap = json.encodeToString<SyncFrame>(swap)
        assertTrue(encodedSwap.contains("swap_device"))
        val decodedSwap = json.decodeFromString<SyncFrame>(encodedSwap)
        assertEquals(swap, decodedSwap)
    }

    @Test
    fun testDecodeRealStateSync() {
        val file = java.io.File("../real_state_sync.json")
        if (file.exists()) {
            val content = file.readText()
            val frame = json.decodeFromString<SyncFrame>(content)
            assertTrue(frame is SyncFrame.StateSync)
            val stateSync = frame as SyncFrame.StateSync
            assertNotNull(stateSync.playbackState)
        }
    }

    @Test
    fun testStatsOnlyHandshakeAndModeFramesSerialization() {
        val req = SyncFrame.HandshakeRequest(
            clientToken = "tok_99",
            deviceName = "Pixel 9",
            clientVersion = "0.2.0",
            deviceId = "android-uuid-1",
            statsOnly = true
        )
        val reqJson = json.encodeToString<SyncFrame>(req)
        assertTrue(reqJson.contains("\"deviceId\":\"android-uuid-1\""))
        assertTrue(reqJson.contains("\"statsOnly\":true"))
        assertEquals(req, json.decodeFromString<SyncFrame>(reqJson))

        // Backward compatibility with legacy JSON omitting deviceId and statsOnly
        val legacyReqJson = """{"type":"handshake_req","clientToken":"tok_legacy","deviceName":"Phone"}"""
        val legacyReq = json.decodeFromString<SyncFrame>(legacyReqJson) as SyncFrame.HandshakeRequest
        assertNull(legacyReq.deviceId)
        assertNull(legacyReq.statsOnly)

        val resp = SyncFrame.HandshakeResponse(
            isApproved = true,
            serverDeviceName = "Prism Desktop",
            sessionId = "sess_1",
            deviceId = "desktop-uuid-1",
            statsOnly = false
        )
        val respJson = json.encodeToString<SyncFrame>(resp)
        assertTrue(respJson.contains("\"deviceId\":\"desktop-uuid-1\""))
        assertTrue(respJson.contains("\"statsOnly\":false"))
        assertEquals(resp, json.decodeFromString<SyncFrame>(respJson))

        val updateFrame = SyncFrame.SyncModeUpdate(statsOnly = true, senderDeviceId = "desktop-uuid-1")
        val updateJson = json.encodeToString<SyncFrame>(updateFrame)
        assertTrue(updateJson.contains("\"type\":\"sync_mode_update\""))
        assertTrue(updateJson.contains("\"statsOnly\":true"))
        assertTrue(updateJson.contains("\"senderDeviceId\":\"desktop-uuid-1\""))
        assertEquals(updateFrame, json.decodeFromString<SyncFrame>(updateJson))

        val queryFrame = SyncFrame.SyncModeQuery(senderDeviceId = "android-uuid-1")
        val queryJson = json.encodeToString<SyncFrame>(queryFrame)
        assertTrue(queryJson.contains("\"type\":\"sync_mode_query\""))
        assertTrue(queryJson.contains("\"senderDeviceId\":\"android-uuid-1\""))
        assertEquals(queryFrame, json.decodeFromString<SyncFrame>(queryJson))
    }

    @Test
    fun testQrPairingUriParsesOptionalDeviceId() {
        val uri = "prism://pair?host=192.168.1.42&port=9876&token=secret123&name=Studio-PC&deviceId=desktop-uuid-42"
        val result = QrPairingParser.parse(uri)
        assertTrue(result.isSuccess)
        val pairing = result.getOrThrow()
        assertEquals("desktop-uuid-42", pairing.endpoint.deviceId)
        assertEquals("192.168.1.42", pairing.endpoint.host)
        assertEquals(9876, pairing.endpoint.port)
    }

    @Test
    fun testUdpDiscoveryPacketSerializationAndFiltering() {
        val packet = PrismUdpDiscoveryPacket(
            magic = PrismUdpDiscoveryPacket.MAGIC_V1,
            deviceId = "desktop-uuid-77",
            deviceName = "Prism Desktop (WORKSTATION)",
            wsPort = 9876,
            platform = "desktop"
        )
        val raw = json.encodeToString(packet)
        assertTrue(raw.contains("\"magic\":\"prism-discover-v1\""))
        assertTrue(raw.contains("\"wsPort\":9876"))
        assertTrue(raw.contains("\"platform\":\"desktop\""))

        val parsed = UdpLanDiscovery.parseDiscoveryPacket(
            rawPayload = raw,
            senderIp = "192.168.1.55",
            selfDeviceId = "android-uuid-1"
        )
        assertNotNull(parsed)
        assertEquals("desktop-uuid-77", parsed!!.id)
        assertEquals("192.168.1.55", parsed.ipAddress)
        assertEquals(9876, parsed.port)
        assertEquals("Prism Desktop (WORKSTATION)", parsed.name)

        // Should ignore self-echoes
        assertNull(
            UdpLanDiscovery.parseDiscoveryPacket(
                rawPayload = raw,
                senderIp = "192.168.1.55",
                selfDeviceId = "desktop-uuid-77"
            )
        )
        // Should ignore client probes without an active desktop wsPort
        val probe = """{"magic":"prism-discover-v1","deviceId":"other-phone","deviceName":"Phone","wsPort":0,"platform":"android"}"""
        assertNull(
            UdpLanDiscovery.parseDiscoveryPacket(
                rawPayload = probe,
                senderIp = "192.168.1.99",
                selfDeviceId = "android-uuid-1"
            )
        )
        assertFalse(parsed.ipAddress.isBlank())
    }
}
