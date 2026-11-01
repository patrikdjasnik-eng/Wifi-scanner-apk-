package cz.rabbithollow.aircrack

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Zjišťuje adresy aktivního síťového spojení telefonu.
 *
 * LAN skener musí před zařazením cíle do fronty zavolat isOwnAddress().
 * Samotné skrytí výsledku až po skenování není bezpečnostní vyloučení.
 */
object LocalAddressExclusion {
    fun currentAddresses(context: Context): Set<String> {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return emptySet()
        val properties: LinkProperties = manager.getLinkProperties(network) ?: return emptySet()

        return properties.linkAddresses
            .mapNotNull { it.address }
            .filter { !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isMulticastAddress }
            .map { normalize(it) }
            .toSet()
    }

    fun isOwnAddress(candidate: InetAddress, ownAddresses: Set<String>): Boolean =
        normalize(candidate) in ownAddresses

    fun isOwnAddress(candidate: String, ownAddresses: Set<String>): Boolean {
        val isNumericIpv4 = candidate.matches(Regex("""\\d{1,3}(\\.\\d{1,3}){3}"""))
        val isNumericIpv6 = candidate.contains(':')
        if (!isNumericIpv4 && !isNumericIpv6) return false
        val parsed = runCatching { InetAddress.getByName(candidate) }.getOrNull() ?: return false
        return isOwnAddress(parsed, ownAddresses)
    }

    private fun normalize(address: InetAddress): String {
        val raw = address.hostAddress.substringBefore('%')
        return when (address) {
            is Inet4Address -> raw
            is Inet6Address -> raw.lowercase()
            else -> raw.lowercase()
        }
    }
}
