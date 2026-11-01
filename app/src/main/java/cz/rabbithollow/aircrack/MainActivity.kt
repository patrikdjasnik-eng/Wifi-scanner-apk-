package cz.rabbithollow.aircrack

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

data class HostResult(val ip: String, val reachable: Boolean, val port: Int)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AirCrackApp(this) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AirCrackApp(context: Context) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Připraveno") }
    var wifi by remember { mutableStateOf(readWifiInfo(context)) }
    var subnet by remember { mutableStateOf("192.168.1") }
    var start by remember { mutableStateOf("1") }
    var end by remember { mutableStateOf("32") }
    var portText by remember { mutableStateOf("80") }
    var busy by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf(listOf<HostResult>()) }
    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold(topBar = { TopAppBar(title = { Text("AirCrack Mobile") }) }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("Wi-Fi diagnostika", style = MaterialTheme.typography.titleLarge)
                    Text(wifi, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { wifi = readWifiInfo(context) }) { Text("Obnovit stav Wi-Fi") }
                }
                item {
                    HorizontalDivider()
                    Text("Kontrola vlastní LAN", style = MaterialTheme.typography.titleLarge)
                    Text("TCP connect check pouze pro rozsah, který vlastníš nebo máš povolený.")
                    OutlinedTextField(subnet, { subnet = it }, label = { Text("První 3 oktety IPv4") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(start, { start = it.filter(Char::isDigit).take(3) }, modifier = Modifier.weight(1f), label = { Text("Od") })
                        OutlinedTextField(end, { end = it.filter(Char::isDigit).take(3) }, modifier = Modifier.weight(1f), label = { Text("Do") })
                    }
                    OutlinedTextField(portText, { portText = it.filter(Char::isDigit).take(5) }, label = { Text("TCP port") }, singleLine = true)
                    Button(enabled = !busy, onClick = {
                        val a = start.toIntOrNull() ?: 1
                        val b = end.toIntOrNull() ?: 32
                        val p = portText.toIntOrNull() ?: 80
                        if (!subnet.matches(Regex("""(?:\d{1,3}\.){2}\d{1,3}""")) ||
                            subnet.split(".").any { it.toIntOrNull() !in 0..255 } ||
                            a !in 1..254 || b !in a..254 || b - a > 63 || p !in 1..65535) {
                            status = "Neplatný rozsah. Rozsah je omezen na max. 64 adres."
                        } else {
                            busy = true
                            results = emptyList()
                            status = "Kontroluji $subnet.$a až $subnet.$b:$p…"
                            scope.launch {
                                results = withContext(Dispatchers.IO) {
                                    (a..b).map { n ->
                                        val ip = "$subnet.$n"
                                        val ok = try {
                                            Socket().use { s -> s.connect(InetSocketAddress(ip, p), 450); true }
                                        } catch (_: Exception) { false }
                                        HostResult(ip, ok, p)
                                    }
                                }
                                status = "Dokončeno: ${results.count { it.reachable }} otevřených TCP spojení."
                                busy = false
                            }
                        }
                    }) { Text(if (busy) "Kontroluji…" else "Spustit LAN kontrolu") }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(status)
                }
                item { HorizontalDivider(); Text("Výsledky", style = MaterialTheme.typography.titleLarge) }
                items(results) { r ->
                    ListItem(
                        headlineContent = { Text(r.ip) },
                        supportingContent = { Text("TCP ${r.port}: ${if (r.reachable) "dostupný" else "bez odpovědi"}") },
                        trailingContent = { Text(if (r.reachable) "OPEN" else "—") }
                    )
                }
                item {
                    HorizontalDivider()
                    Text("PCAP / Wireshark", style = MaterialTheme.typography.titleLarge)
                    Text("Android bez rootu neposkytuje běžné aplikaci monitor mode. Offline import PCAP analyzátoru doplníme v další iteraci; tato verze nezachytává cizí provoz.")
                    Text("Verze 0.1.0 • Bez rootu • Lokální diagnostika", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun readWifiInfo(context: Context): String {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = cm.activeNetwork
    val caps = cm.getNetworkCapabilities(network)
    val transport = when {
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobilní data"
        else -> "Neznámé / offline"
    }
    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    val info = wm.connectionInfo
    return buildString {
        append("Připojení: $transport\n")
        append("SSID: ${info.ssid ?: "nedostupné"}\n")
        append("BSSID: ${info.bssid ?: "nedostupné"}\n")
        append("RSSI: ${info.rssi} dBm • Frekvence: ${info.frequency} MHz\n")
        append("Link speed: ${info.linkSpeed} Mbps\n")
        append("IP: ${android.text.format.Formatter.formatIpAddress(info.ipAddress)}")
    }
}
