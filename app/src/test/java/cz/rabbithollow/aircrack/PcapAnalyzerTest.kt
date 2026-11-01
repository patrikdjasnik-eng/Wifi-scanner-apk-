package cz.rabbithollow.aircrack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcapAnalyzerTest {
    @Test
    fun parsesClassicEthernetIpv4TcpCapture() {
        val global = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0xa1b2c3d4.toInt()).putShort(2).putShort(4)
            .putInt(0).putInt(0).putInt(65535).putInt(1).array()
        val frame = ByteArray(54)
        frame[12] = 0x08; frame[13] = 0x00
        frame[14] = 0x45
        frame[16] = 0; frame[17] = 40
        frame[23] = 6
        frame[26] = 192.toByte(); frame[27] = 168.toByte(); frame[28] = 0; frame[29] = 2
        frame[30] = 192.toByte(); frame[31] = 168.toByte(); frame[32] = 0; frame[33] = 1
        frame[34] = 0x30; frame[35] = 0x39
        frame[36] = 0; frame[37] = 80
        val packetHeader = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1).putInt(0).putInt(frame.size).putInt(frame.size).array()
        val capture = global + packetHeader + frame

        val result = PcapAnalyzer.parse(ByteArrayInputStream(capture))

        assertEquals("PCAP", result.format)
        assertEquals(1, result.packets)
        assertEquals(1, result.ipv4)
        assertEquals(1, result.tcp)
        assertEquals(0, result.udp)
        assertTrue(result.ports.any { it.port == 80 && it.protocol == "TCP" })
        assertTrue(result.endpoints.any { it.address == "192.168.0.2" })
    }

    @Test
    fun rejectsUnknownFileFormat() {
        try {
            PcapAnalyzer.parse(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5)))
            throw AssertionError("Neznámý formát musí být odmítnut.")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("Neznámý formát"))
        }
    }
}
