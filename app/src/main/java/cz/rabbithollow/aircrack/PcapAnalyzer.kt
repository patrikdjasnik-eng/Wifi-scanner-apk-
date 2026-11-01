package cz.rabbithollow.aircrack

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class PcapEndpoint(val address: String, val packets: Int, val bytes: Long)
data class PcapPort(val port: Int, val protocol: String, val packets: Int)
data class PcapAnalysis(
    val format: String,
    val packets: Int,
    val capturedBytes: Long,
    val tcp: Int,
    val udp: Int,
    val icmp: Int,
    val arp: Int,
    val ipv4: Int,
    val ipv6: Int,
    val truncated: Int,
    val endpoints: List<PcapEndpoint>,
    val ports: List<PcapPort>,
    val warnings: List<String>
)

/** Offline parser classic PCAP + PCAPNG. Čte metadata hlaviček, nikoli payloady aplikací. */
object PcapAnalyzer {
    private const val MAX_FILE = 64 * 1024 * 1024
    private const val MAX_PACKETS = 250_000

    fun parse(input: InputStream): PcapAnalysis {
        val data = input.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_FILE) { "PCAP soubor je větší než 64 MiB." }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
        require(data.size >= 4) { "Soubor je příliš krátký nebo prázdný." }
        val magic = data.copyOfRange(0, 4).joinToString("") { "%02x".format(it) }
        return when (magic) {
            "d4c3b2a1" -> parseClassic(data, ByteOrder.LITTLE_ENDIAN, false)
            "a1b2c3d4" -> parseClassic(data, ByteOrder.BIG_ENDIAN, false)
            "4d3cb2a1" -> parseClassic(data, ByteOrder.LITTLE_ENDIAN, true)
            "a1b23c4d" -> parseClassic(data, ByteOrder.BIG_ENDIAN, true)
            "0a0d0d0a" -> parsePcapNg(data)
            else -> error("Neznámý formát. Podporován je PCAP a PCAPNG.")
        }
    }

    private class Accumulator(val format: String, val capturedBytes: Long) {
        var packets = 0
        var tcp = 0
        var udp = 0
        var icmp = 0
        var arp = 0
        var ipv4 = 0
        var ipv6 = 0
        var truncated = 0
        val endpointPackets = linkedMapOf<String, Int>()
        val endpointBytes = linkedMapOf<String, Long>()
        val ports = linkedMapOf<Pair<String, Int>, Int>()
        val warnings = mutableListOf<String>()

        fun packet(bytes: ByteArray, offset: Int, length: Int, linkType: Int) {
            if (packets >= MAX_PACKETS) {
                if ("Analýza byla omezena na 250 000 paketů." !in warnings) warnings += "Analýza byla omezena na 250 000 paketů."
                return
            }
            packets++
            if (offset < 0 || length <= 0 || offset + length > bytes.size) { truncated++; return }
            var pos = offset
            var etherType = -1
            when (linkType) {
                1 -> {
                    if (length < 14) { truncated++; return }
                    etherType = u16(bytes, pos + 12, ByteOrder.BIG_ENDIAN)
                    pos += 14
                    if (etherType == 0x8100 || etherType == 0x88a8) {
                        if (offset + length < pos + 4) { truncated++; return }
                        etherType = u16(bytes, pos + 2, ByteOrder.BIG_ENDIAN); pos += 4
                    }
                }
                101 -> {
                    val version = (bytes[pos].toInt() ushr 4) and 0xf
                    etherType = if (version == 4) 0x0800 else if (version == 6) 0x86dd else -1
                }
                113 -> {
                    if (length < 16) { truncated++; return }
                    etherType = u16(bytes, pos + 14, ByteOrder.BIG_ENDIAN); pos += 16
                }
                else -> { if (packets == 1) warnings += "Link type $linkType není podporován; použij Ethernet nebo raw IP."; return }
            }
            when (etherType) {
                0x0806 -> arp++
                0x0800 -> parseIpv4(bytes, pos, offset + length)
                0x86dd -> parseIpv6(bytes, pos, offset + length)
            }
        }

        private fun parseIpv4(b: ByteArray, p: Int, end: Int) {
            if (p + 20 > end) { truncated++; return }
            val ihl = (b[p].toInt() and 0xf) * 4
            if (ihl < 20 || p + ihl > end) { truncated++; return }
            ipv4++
            val src = (p + 12 until p + 16).joinToString(".") { (b[it].toInt() and 255).toString() }
            val dst = (p + 16 until p + 20).joinToString(".") { (b[it].toInt() and 255).toString() }
            val protocol = b[p + 9].toInt() and 255
            transport(b, p + ihl, end, protocol, src, dst)
        }

        private fun parseIpv6(b: ByteArray, p: Int, end: Int) {
            if (p + 40 > end) { truncated++; return }
            ipv6++
            val src = (p + 8 until p + 24).chunked(2).joinToString(":") { "%02x%02x".format(b[it[0]], b[it[1]]) }
            val dst = (p + 24 until p + 40).chunked(2).joinToString(":") { "%02x%02x".format(b[it[0]], b[it[1]]) }
            transport(b, p + 40, end, b[p + 6].toInt() and 255, src, dst)
        }

        private fun transport(b: ByteArray, p: Int, end: Int, protocol: Int, src: String, dst: String) {
            endpointPackets[src] = (endpointPackets[src] ?: 0) + 1
            endpointPackets[dst] = (endpointPackets[dst] ?: 0) + 1
            endpointBytes[src] = (endpointBytes[src] ?: 0L) + (end - p).coerceAtLeast(0)
            endpointBytes[dst] = (endpointBytes[dst] ?: 0L) + (end - p).coerceAtLeast(0)
            when (protocol) {
                6, 17 -> {
                    if (p + 4 > end) { truncated++; return }
                    val name = if (protocol == 6) "TCP" else "UDP"
                    if (protocol == 6) tcp++ else udp++
                    val sourcePort = u16(b, p, ByteOrder.BIG_ENDIAN)
                    val destPort = u16(b, p + 2, ByteOrder.BIG_ENDIAN)
                    ports[name to sourcePort] = (ports[name to sourcePort] ?: 0) + 1
                    ports[name to destPort] = (ports[name to destPort] ?: 0) + 1
                }
                1, 58 -> icmp++
            }
        }

        fun finish() = PcapAnalysis(
            format, packets, capturedBytes, tcp, udp, icmp, arp, ipv4, ipv6, truncated,
            endpointPackets.keys.map { PcapEndpoint(it, endpointPackets[it] ?: 0, endpointBytes[it] ?: 0L) }
                .sortedByDescending { it.packets }.take(20),
            ports.map { PcapPort(it.key.second, it.key.first, it.value) }
                .sortedByDescending { it.packets }.take(20),
            warnings
        )
    }

    private fun parseClassic(data: ByteArray, order: ByteOrder, nano: Boolean): PcapAnalysis {
        require(data.size >= 24) { "PCAP hlavička je neúplná." }
        val header = ByteBuffer.wrap(data, 0, 24).order(order)
        header.int
        val major = header.short.toInt() and 0xffff
        val minor = header.short.toInt() and 0xffff
        require(major == 2) { "Nepodporovaná verze PCAP $major.$minor." }
        header.int
        header.int
        header.int
        val linkType = header.int
        val acc = Accumulator(if (nano) "PCAP nanosekundový" else "PCAP", data.size.toLong())
        var pos = 24
        while (pos + 16 <= data.size && acc.packets < MAX_PACKETS) {
            val h = ByteBuffer.wrap(data, pos, 16).order(order)
            h.int; h.int
            val included = h.int
            h.int
            pos += 16
            if (included < 0 || included > data.size - pos) { acc.truncated++; break }
            acc.packet(data, pos, included, linkType)
            pos += included
        }
        if (pos < data.size && acc.packets >= MAX_PACKETS) acc.warnings += "Další pakety nebyly analyzovány kvůli limitu."
        return acc.finish()
    }

    private fun parsePcapNg(data: ByteArray): PcapAnalysis {
        var pos = 0
        var order = ByteOrder.LITTLE_ENDIAN
        var linkType = 1
        data class PcapInterface(val linkType: Int, val snapLength: Int)
        val interfaces = mutableListOf<PcapInterface>()
        val acc = Accumulator("PCAPNG", data.size.toLong())
        while (pos + 12 <= data.size && acc.packets < MAX_PACKETS) {
            val typeBytes = data.copyOfRange(pos, pos + 4)
            if (typeBytes.contentEquals(byteArrayOf(0x0a, 0x0d, 0x0d, 0x0a))) {
                if (pos + 12 > data.size) { acc.truncated++; break }
                val bom = data.copyOfRange(pos + 8, pos + 12)
                order = when {
                    bom.contentEquals(byteArrayOf(0x4d, 0x3c, 0x2b, 0x1a)) -> ByteOrder.LITTLE_ENDIAN
                    bom.contentEquals(byteArrayOf(0x1a, 0x2b, 0x3c, 0x4d)) -> ByteOrder.BIG_ENDIAN
                    else -> error("PCAPNG má neplatný byte-order magic.")
                }
                interfaces.clear()
            }
            val blockType = u32(data, pos, order)
            val blockLength = u32(data, pos + 4, order).toInt()
            if (blockLength < 12 || blockLength > data.size - pos) { acc.truncated++; break }
            val end = pos + blockLength
            if (u32(data, end - 4, order).toInt() != blockLength) { acc.truncated++; break }
            when (blockType) {
                1L -> {
                    if (blockLength >= 20) interfaces += PcapInterface(u16(data, pos + 8, order), u32(data, pos + 12, order).toInt().coerceAtLeast(0))
                }
                6L -> {
                    if (blockLength >= 32) {
                        val interfaceId = u32(data, pos + 8, order).toInt()
                        val captured = u32(data, pos + 20, order).toInt()
                        val dataStart = pos + 28
                        if (captured >= 0 && dataStart + captured <= end - 4) {
                            acc.packet(data, dataStart, captured, interfaces.getOrElse(interfaceId) { PcapInterface(1, 65_535) }.linkType)
                        } else acc.truncated++
                    }
                }
                2L -> {
                    if (blockLength >= 16) {
                        val interfaceId = 0
                        val originalLength = u32(data, pos + 8, order).toInt().coerceAtLeast(0)
                        val iface = interfaces.getOrElse(interfaceId) { PcapInterface(1, 65_535) }
                        val available = (end - 16).coerceAtLeast(0)
                        val captured = minOf(originalLength, iface.snapLength, available)
                        if (captured > 0) acc.packet(data, pos + 12, captured, iface.linkType)
                        else if (originalLength > 0) acc.truncated++
                    }
                }
            }
            pos = end
        }
        return acc.finish()
    }

    private fun u16(data: ByteArray, offset: Int, order: ByteOrder): Int {
        if (offset < 0 || offset + 2 > data.size) return 0
        return ByteBuffer.wrap(data, offset, 2).order(order).short.toInt() and 0xffff
    }

    private fun u32(data: ByteArray, offset: Int, order: ByteOrder): Long {
        if (offset < 0 || offset + 4 > data.size) return 0
        return ByteBuffer.wrap(data, offset, 4).order(order).int.toLong() and 0xffffffffL
    }
}
