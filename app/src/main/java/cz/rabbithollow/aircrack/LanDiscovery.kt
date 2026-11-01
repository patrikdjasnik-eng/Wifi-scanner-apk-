package cz.rabbithollow.aircrack

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.ConnectException

data class DiscoveredDevice(
    val address: String,
    val hostname: String?,
    val method: String,
    val openPorts: List<Int>,
    val serviceHints: List<String> = emptyList(),
    val latencyMs: Long? = null,
    val serviceTypes: List<String> = emptyList(),
    val discoverySources: List<String> = emptyList(),
    val advertisedName: String? = null,
    val tcpRejected: Boolean = false,
    val reverseHostname: String? = null,
    val netbiosName: String? = null,
    val connectLatencyMs: Long? = null
)

enum class LanScanProfile { QUICK, DEEP }

data class LanScanResult(
    val subnet: String,
    val ownAddresses: Set<String>,
    val devices: List<DiscoveredDevice>,
    val checkedHosts: Int,
    val gatewayAddress: String? = null
)

/**
 * Aktivní, omezené discovery pouze v IPv4 podsíti právě připojené sítě.
 * Používá systémový reachability test a TCP connect sondy bez aplikačních payloadů.
 */
object LanDiscovery {
    private const val CONNECT_TIMEOUT_MS = 350
    private const val MAX_PARALLEL_HOSTS = 24
    private const val MAX_PARALLEL_PORTS = 64

    // Porty reprezentují běžné administrační, sdílecí, tiskové, streamovací a mobilní služby.
    // Samotný otevřený port není důkaz výrobce ani konkrétního modelu.
    private val portsToCheck = listOf(
        22, 23, 53, 80, 81, 135, 139, 443, 445, 548, 554, 515, 631,
        1883, 2049, 3389, 5000, 5001, 5357, 5555, 5900, 62078,
        7000, 7001, 8008, 8009, 8060, 8080, 8081, 8443, 8554,
        8883, 8888, 9000, 9100, 32400
    )

    private val quickPorts = listOf(22, 53, 80, 443, 445, 554, 631, 1883, 3389, 5000, 5555, 5900, 7000, 8008, 8009, 8080, 8443, 9100, 32400)

    private val serviceNames = mapOf(
        22 to "SSH", 23 to "Telnet", 53 to "DNS", 80 to "HTTP",
        81 to "HTTP-alt", 135 to "MS RPC", 139 to "NetBIOS",
        443 to "HTTPS", 445 to "SMB", 548 to "AFP",
        554 to "RTSP", 515 to "LPD tisk", 631 to "IPP tisk",
        1883 to "MQTT", 2049 to "NFS", 3389 to "RDP",
        5000 to "HTTP / NAS API", 5001 to "HTTPS / NAS API",
        5357 to "WSD", 5555 to "ADB TCP (možné)", 5900 to "VNC",
        62078 to "Apple device service (možné)", 7000 to "AirPlay (možné)",
        7001 to "AirPlay (možné)", 8008 to "Cast / HTTP (možné)",
        8009 to "Cast (možné)", 8060 to "Multimédia (možné)",
        8080 to "HTTP-alt", 8081 to "HTTP-alt", 8443 to "HTTPS-alt",
        8554 to "RTSP-alt", 8883 to "MQTT TLS", 8888 to "HTTP-alt",
        9000 to "HTTP / API (možné)", 9100 to "RAW tisk",
        32400 to "Plex Media Server (možné)"
    )

    suspend fun scan(context: Context, profile: LanScanProfile = LanScanProfile.QUICK, onProgress: (Int, Int) -> Unit = { _, _ -> }): LanScanResult =
        withContext(Dispatchers.IO) {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = connectivity.activeNetwork ?: error("Telefon není připojen k aktivní síti.")
            val properties: LinkProperties = connectivity.getLinkProperties(network)
                ?: error("Android neposkytl parametry aktivní sítě.")
            val localLink = properties.linkAddresses.firstOrNull {
                it.address is Inet4Address && !it.address.isLoopbackAddress && !it.address.isLinkLocalAddress
            } ?: error("Aktivní síť nemá použitelnou IPv4 adresu.")
            val local = localLink.address as Inet4Address
            val prefix = localLink.prefixLength
            require(prefix in 24..30) {
                "Podsíť má prefix /$prefix. Automatický sken je omezen na /24 až /30 (nejvýše 254 adres)."
            }

            val own = properties.linkAddresses.mapNotNull { it.address }
                .filter { !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isMulticastAddress }
                .map { it.hostAddress.substringBefore('%') }
                .toSet()
            val bytes = local.address
            val ipNumber = ((bytes[0].toLong() and 255) shl 24) or
                ((bytes[1].toLong() and 255) shl 16) or
                ((bytes[2].toLong() and 255) shl 8) or
                (bytes[3].toLong() and 255)
            val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
            val networkNumber = ipNumber and mask
            val broadcast = networkNumber or (mask xor 0xffffffffL)
            val candidates = (networkNumber + 1 until broadcast).map(::number).filterNot { it in own }
            require(candidates.size in 1..254) { "Rozsah obsahuje příliš mnoho adres pro bezpečný automatický sken." }

            val subnet = "${number(networkNumber)}/$prefix"
            val gateway = properties.routes.firstOrNull { it.isDefaultRoute }?.gateway
                ?.takeIf { it is Inet4Address }?.hostAddress
            val hostSemaphore = Semaphore(MAX_PARALLEL_HOSTS)
            val portSemaphore = Semaphore(MAX_PARALLEL_PORTS)
            val selectedPorts = if (profile == LanScanProfile.DEEP) portsToCheck else quickPorts
            var completed = 0
            val found = coroutineScope {
                candidates.map { address ->
                    async(Dispatchers.IO) {
                        hostSemaphore.withPermit {
                            val result = probe(address, portSemaphore, selectedPorts)
                            val current = synchronized(this@LanDiscovery) { ++completed }
                            onProgress(current, candidates.size)
                            result
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            // Druhá vrstva: lokální DNS-SD/mDNS a SSDP/UPnP. Výsledky se slučují
            // podle IPv4 adresy; samotná služba může odhalit hosta, který neodpovídá na ping.
            val observations = runCatching { NetworkServiceDiscovery.scan(context) }.getOrDefault(emptyList())
            val merged = found.associateBy { it.address }.toMutableMap()
            observations
                .filter { it.address in candidates }
                .forEach { observation ->
                    val previous = merged[observation.address]
                    val sourceHint = "${observation.source}: ${observation.serviceType}"
                    val hints = (previous?.serviceHints.orEmpty() + listOfNotNull(sourceHint, observation.detail))
                        .distinct()
                    val sources = (previous?.discoverySources.orEmpty() + observation.source).distinct()
                    val types = (previous?.serviceTypes.orEmpty() + observation.serviceType).distinct()
                    merged[observation.address] = if (previous == null) {
                        DiscoveredDevice(
                            address = observation.address,
                            hostname = null,
                            method = observation.source,
                            openPorts = emptyList(),
                            serviceHints = hints,
                            serviceTypes = types,
                            discoverySources = sources,
                            advertisedName = observation.advertisedName
                        )
                    } else {
                        previous.copy(
                            hostname = previous.hostname,
                            method = (previous.method.split(" + ") + observation.source).distinct().joinToString(" + "),
                            serviceHints = hints,
                            serviceTypes = types,
                            discoverySources = sources,
                            advertisedName = previous.advertisedName ?: observation.advertisedName
                        )
                    }
                }
            val enriched = NetworkEnrichment.enrich(merged.values.sortedBy { it.address })
            LanScanResult(subnet, own, enriched, candidates.size, gateway)
        }

    private suspend fun probe(address: String, portSemaphore: Semaphore, ports: List<Int>): DiscoveredDevice? = coroutineScope {
        val startedAt = System.nanoTime()
        val reachability = async(Dispatchers.IO) {
            runCatching { InetAddress.getByName(address).isReachable(700) }.getOrDefault(false)
        }
        val portResults = ports.map { port ->
            async(Dispatchers.IO) {
                portSemaphore.withPermit {
                    try {
                        val started = System.nanoTime()
                        Socket().use { socket ->
                            socket.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS)
                        }
                        Triple(port, false, ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L))
                    } catch (_: ConnectException) {
                        // Aktivní TCP RST/odmítnutí je také známka, že cesta k hostu odpovídá.
                        Triple(null, true, null)
                    } catch (_: Exception) {
                        Triple(null, false, null)
                    }
                }
            }
        }.awaitAll()
        val openPorts = portResults.mapNotNull { it.first }.distinct().sorted()
        val connectLatency = portResults.mapNotNull { it.third }.minOrNull()
        val tcpRejected = portResults.any { it.second }
        val reachable = reachability.await()
        if (!reachable && openPorts.isEmpty() && !tcpRejected) return@coroutineScope null

        val methods = buildList {
            if (reachable) add("Systémový test dostupnosti")
            if (openPorts.isNotEmpty()) add("TCP connect")
            if (tcpRejected) add("TCP aktivní odmítnutí")
        }
        val elapsed = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(0L)
        DiscoveredDevice(
            address = address,
            hostname = null,
            method = methods.joinToString(" + "),
            openPorts = openPorts,
            serviceHints = openPorts.mapNotNull(serviceNames::get),
            latencyMs = elapsed,
            tcpRejected = tcpRejected,
            connectLatencyMs = connectLatency
        )
    }

    private fun number(value: Long): String =
        listOf(24, 16, 8, 0).joinToString(".") { shift ->
            ((value shr shift) and 255).toString()
        }
}
