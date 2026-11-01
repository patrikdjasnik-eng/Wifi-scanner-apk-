package cz.rabbithollow.aircrack

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class ServiceObservation(
    val address: String,
    val advertisedName: String?,
    val serviceType: String,
    val source: String,
    val detail: String? = null
)

/**
 * Doplňkové lokální discovery pomocí Android NSD (DNS-SD/mDNS) a SSDP/UPnP.
 * Implementace je původní a používá veřejná Android/Java API; nevyžaduje root.
 */
object NetworkServiceDiscovery {
    private const val DISCOVERY_WINDOW_MS = 1_200L
    private const val SSDP_WINDOW_MS = 1_800L
    private const val SSDP_GROUP = "239.255.255.250"
    private const val SSDP_PORT = 1900

    private val serviceTypes = listOf(
        "_ssh._tcp.",
        "_smb._tcp.",
        "_ipp._tcp.",
        "_printer._tcp.",
        "_airplay._tcp.",
        "_raop._tcp.",
        "_googlecast._tcp.",
        "_hap._tcp.",
        "_matter._tcp."
    )

    suspend fun scan(context: Context): List<ServiceObservation> = withContext(Dispatchers.IO) {
        val lock = runCatching {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifi.createMulticastLock("rabbithollow-mdns").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        try {
            coroutineScope {
                val nsd = async { discoverMdns(context) }
                val ssdp = async { discoverSsdp() }
                (nsd.await() + ssdp.await())
                    .distinctBy { "${it.address}|${it.source}|${it.serviceType}|${it.advertisedName}" }
                    .sortedWith(compareBy({ it.address }, { it.serviceType }))
            }
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
    }

    private suspend fun discoverMdns(context: Context): List<ServiceObservation> {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return emptyList()
        val results = mutableListOf<ServiceObservation>()
        // NSD resolve požadavky procházíme sekvenčně kvůli limitům Android NsdManager.
        for (type in serviceTypes) results += discoverMdnsType(manager, type)
        return results
    }

    private suspend fun discoverMdnsType(manager: NsdManager, type: String): List<ServiceObservation> {
        val found = ConcurrentHashMap<String, ServiceObservation>()
        val queue = java.util.concurrent.ConcurrentLinkedQueue<NsdServiceInfo>()
        val resolving = AtomicBoolean(false)
        val stopped = AtomicBoolean(false)
        lateinit var resolveNext: () -> Unit

        resolveNext = {
            val shouldStart = resolving.compareAndSet(false, true)
            if (shouldStart) {
                val next = queue.poll()
                if (next == null) {
                    resolving.set(false)
                    if (queue.isNotEmpty()) resolveNext()
                } else {
                    try {
                        manager.resolveService(next, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            resolving.set(false)
                            resolveNext()
                        }

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val address = (info.host as? Inet4Address)?.hostAddress
                            if (address != null) {
                                val key = "$address|${info.serviceType}|${info.serviceName}"
                                found[key] = ServiceObservation(
                                    address = address,
                                    advertisedName = info.serviceName.takeIf { it.isNotBlank() },
                                    serviceType = info.serviceType.trimEnd('.'),
                                    source = "mDNS / DNS-SD",
                                    detail = "TCP port ${info.port}"
                                )
                            }
                            resolving.set(false)
                            resolveNext()
                        }
                        })
                    } catch (_: Exception) {
                        resolving.set(false)
                        resolveNext()
                    }
                }
            }
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains(type.removeSuffix("."), ignoreCase = true)) return
                queue.offer(serviceInfo)
                resolveNext()
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { stopped.set(true) }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int): Unit {
                stopped.set(true)
                runCatching { manager.stopServiceDiscovery(this) }
                Unit
            }
        }

        try {
            manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
            delay(DISCOVERY_WINDOW_MS)
        } catch (_: Exception) {
            // NSD nemusí být dostupné na každém zařízení nebo síťovém rozhraní.
        } finally {
            if (stopped.compareAndSet(false, true)) runCatching { manager.stopServiceDiscovery(listener) }
        }
        return found.values.toList()
    }

    private suspend fun discoverSsdp(): List<ServiceObservation> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, ServiceObservation>()
        val request = (
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: $SSDP_GROUP:$SSDP_PORT\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: 1\r\n" +
                "ST: ssdp:all\r\n\r\n"
            ).toByteArray(Charsets.US_ASCII)

        try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 250
                socket.broadcast = true
                val destination = InetAddress.getByName(SSDP_GROUP)
                socket.send(DatagramPacket(request, request.size, destination, SSDP_PORT))
                val buffer = ByteArray(8_192)
                val deadline = System.currentTimeMillis() + SSDP_WINDOW_MS
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        socket.receive(packet)
                        val address = (packet.address as? Inet4Address)?.hostAddress ?: continue
                        val headers = parseHeaders(String(packet.data, packet.offset, packet.length, Charsets.ISO_8859_1))
                        val st = headers["st"] ?: headers["nt"] ?: "UPnP zařízení"
                        val server = headers["server"]
                        val usn = headers["usn"]
                        val key = "$address|$st"
                        found[key] = ServiceObservation(
                            address = address,
                            advertisedName = null,
                            serviceType = st,
                            source = "SSDP / UPnP",
                            detail = server?.take(180)
                        )
                    } catch (_: SocketTimeoutException) {
                        // Krátký timeout umožní průběžně kontrolovat konec časového okna.
                    }
                }
            }
        } catch (_: Exception) {
            // Multicast může být blokován routerem, OS nebo VPN; ostatní discovery pokračuje.
        }
        found.values.toList()
    }

    private fun parseHeaders(response: String): Map<String, String> =
        response.lineSequence().drop(1).mapNotNull { line ->
            val separator = line.indexOf(':')
            if (separator <= 0) null
            else line.substring(0, separator).trim().lowercase(Locale.ROOT) to
                line.substring(separator + 1).trim()
        }.toMap()
}
