package cz.rabbithollow.aircrack

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

object NetworkEnrichment {
    suspend fun enrich(devices: List<DiscoveredDevice>): List<DiscoveredDevice> = withContext(Dispatchers.IO) {
        coroutineScope {
            val semaphore = kotlinx.coroutines.sync.Semaphore(12)
            devices.map { device ->
                async {
                    semaphore.acquire()
                    try {
                        val reverse = withTimeoutOrNull(900) {
                            runCatching {
                                InetAddress.getByName(device.address).canonicalHostName
                                    .takeIf { it.isNotBlank() && it != device.address && !it.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}")) }
                            }.getOrNull()
                        }
                        val netbios = withTimeoutOrNull(650) { queryNetbios(device.address) }
                        device.copy(
                            reverseHostname = reverse,
                            netbiosName = netbios,
                            hostname = device.hostname ?: reverse
                        )
                    } finally {
                        semaphore.release()
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun queryNetbios(address: String): String? = withContext(Dispatchers.IO) {
        val query = ByteBuffer.allocate(50).order(ByteOrder.BIG_ENDIAN).apply {
            putShort(0x4A21.toShort()) // Transaction ID
            putShort(0x0000.toShort()) // Flags
            putShort(0x0001.toShort()) // Questions
            putShort(0); putShort(0); putShort(0)
            put(0x20.toByte())
            val encoded = encodeNetbiosName("*")
            put(encoded)
            putShort(0x0021.toShort()) // NBSTAT
            putShort(0x0001.toShort()) // IN
        }.array()

        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 350
                socket.send(DatagramPacket(query, query.size, InetAddress.getByName(address), 137))
                val buffer = ByteArray(1500)
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                parseNetbiosName(packet.data, packet.length)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun encodeNetbiosName(name: String): ByteArray {
        val raw = (name.padEnd(15, ' ').take(15) + "\u0000").toByteArray(Charsets.US_ASCII)
        val encoded = ByteArray(32)
        raw.forEachIndexed { index, byte ->
            val value = byte.toInt() and 0xff
            encoded[index * 2] = ((value ushr 4) + 0x41).toByte()
            encoded[index * 2 + 1] = ((value and 0x0f) + 0x41).toByte()
        }
        return byteArrayOf(32) + encoded + byteArrayOf(0)
    }

    private fun parseNetbiosName(data: ByteArray, length: Int): String? {
        return try {
            if (length < 60) return null
            val buffer = ByteBuffer.wrap(data, 0, length).order(ByteOrder.BIG_ENDIAN)
            buffer.position(56)
            val count = buffer.get().toInt() and 0xff
            if (count == 0 || count > 32) return null
            for (index in 0 until count) {
                if (buffer.remaining() < 18) return null
                val raw = ByteArray(15)
                buffer.get(raw)
                val suffix = buffer.get().toInt() and 0xff
                val flags = buffer.short.toInt() and 0xffff
                val candidate = String(raw, Charsets.US_ASCII).trim()
                val group = (flags and 0x8000) != 0
                if (candidate.isNotBlank() && suffix == 0x00 && !group) return candidate
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
