package cz.rabbithollow.aircrack

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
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

data class DiscoveredDevice(
    val address: String,
    val hostname: String?,
    val method: String
)

data class LanScanResult(
    val subnet: String,
    val ownAddresses: Set<String>,
    val devices: List<DiscoveredDevice>,
    val checkedHosts: Int
)

/**
 * Omezená detekce živých zařízení v aktuální IPv4 podsíti.
 * Běží pouze v podsíti aktivního spojení a nikdy neprobuje vlastní IP telefonu.
 */
object LanDiscovery {
    suspend fun scan(context: Context, onProgress: (Int, Int) -> Unit = { _, _ -> }): LanScanResult =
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

            val ip = local.address
            val ipNumber = ((ip[0].toLong() and 255) shl 24) or
                ((ip[1].toLong() and 255) shl 16) or
                ((ip[2].toLong() and 255) shl 8) or
                (ip[3].toLong() and 255)
            val mask = (0xffffffffL shl (32 - prefix)) and 0xffffffffL
            val networkNumber = ipNumber and mask
            val broadcast = networkNumber or (mask xor 0xffffffffL)
            val total = (broadcast - networkNumber - 1).toInt()
            require(total in 1..254) { "Rozsah obsahuje příliš mnoho adres pro bezpečný automatický sken." }

            val subnet = "${number(networkNumber)} /$prefix"
            val candidates = (networkNumber + 1 until broadcast).map(::number)
                .filterNot { it in own }
            val semaphore = Semaphore(32)
            var completed = 0
            val found = coroutineScope {
                candidates.map { address ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val result = probe(address)
                            synchronized(this@LanDiscovery) {
                                completed += 1
                                onProgress(completed, candidates.size)
                            }
                            result
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            LanScanResult(subnet, own, found.sortedBy { it.address }, candidates.size)
        }

    private fun probe(address: String): DiscoveredDevice? {
        return try {
            val target = InetAddress.getByName(address)
            if (!target.isReachable(700)) return null
            val hostname = runCatching { target.canonicalHostName }
                .getOrNull()?.takeIf { it != address }
            DiscoveredDevice(address, hostname, "Odpověď na test dostupnosti Androidu")
        } catch (_: Exception) {
            null
        }
    }

    private fun number(value: Long): String =
        listOf(24, 16, 8, 0).joinToString(".") { shift ->
            ((value shr shift) and 255).toString()
        }
}
