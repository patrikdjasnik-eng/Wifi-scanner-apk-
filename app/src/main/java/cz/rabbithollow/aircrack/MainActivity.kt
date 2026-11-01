package cz.rabbithollow.aircrack

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.ClipData
import android.content.ClipboardManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import android.os.Bundle
import android.provider.Settings
import android.bluetooth.le.ScanCallback
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect

import androidx.compose.animation.core.*
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF65E0D0),
                    onPrimary = Color(0xFF06201E),
                    secondary = Color(0xFF8BA8FF),
                    background = Color(0xFF080B12),
                    surface = Color(0xFF111827),
                    surfaceVariant = Color(0xFF1A2638),
                    onSurface = Color(0xFFF1F4FA),
                    onSurfaceVariant = Color(0xFFA5B0C4),
                    outline = Color(0xFF303B52)
                ),
                shapes = Shapes(
                    extraSmall = RoundedCornerShape(8.dp),
                    small = RoundedCornerShape(12.dp),
                    medium = RoundedCornerShape(20.dp),
                    large = RoundedCornerShape(26.dp),
                    extraLarge = RoundedCornerShape(30.dp)
                )
            ) { WifiAnalyzerScreen(this) }
        }
    }
}

private data class WifiNetwork(
    val ssid: String, val bssid: String, val frequency: Int, val rssi: Int,
    val capabilities: String, val channelWidth: String, val ageSeconds: Long
) {
    val band: String get() = when (frequency) {
        in 2400..2500 -> "2,4 GHz"
        in 4900..5900 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        else -> "Neznámé pásmo"
    }
    val signalLabel: String get() = when {
        rssi >= -50 -> "Výborný"
        rssi >= -60 -> "Velmi dobrý"
        rssi >= -67 -> "Dobrý"
        rssi >= -75 -> "Slabší"
        else -> "Slabý"
    }
    val signalPercent: Int get() = ((rssi + 100).coerceIn(0, 70) * 100 / 70)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WifiAnalyzerScreen(context: Context) {
    val manager = remember { context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager }
    val scope = rememberCoroutineScope()
    var networks by remember { mutableStateOf<List<WifiNetwork>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Zapni Wi-Fi a spusť skenování.") }
    var lastScan by remember { mutableStateOf("Zatím neproběhlo") }
    var selectedTab by remember { mutableIntStateOf(7) }
    var search by remember { mutableStateOf("") }
    var bandFilter by remember { mutableStateOf("Vše") }
    var privacyMode by remember { mutableStateOf(context.getSharedPreferences("privacy", Context.MODE_PRIVATE).getBoolean("stealth_mode", true)) }
    var ownAddresses by remember { mutableStateOf(LocalAddressExclusion.currentAddresses(context)) }
    val locationManager = remember { context.getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    var locationEnabled by remember { mutableStateOf(Build.VERSION.SDK_INT < 28 || locationManager.isLocationEnabled) }
    var pcapAnalysis by remember { mutableStateOf<PcapAnalysis?>(null) }
    var pcapStatus by remember { mutableStateOf("Importuj PCAP nebo PCAPNG soubor pro offline analýzu.") }
    var pcapFileName by remember { mutableStateOf("") }
    val pcapPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pcapFileName = uri.lastPathSegment ?: "Zachycený provoz"
            pcapStatus = "Načítám a analyzuji soubor lokálně…"
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { PcapAnalyzer.parse(it) }
                            ?: error("Soubor nelze otevřít.")
                    }
                }.onSuccess {
                    pcapAnalysis = it
                    pcapStatus = "Offline analýza dokončena."
                }.onFailure {
                    pcapAnalysis = null
                    pcapStatus = "Analýza selhala: ${it.message ?: "neznámá chyba"}"
                }
            }
        }
    }

    fun permitted(): Boolean {
        val location = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return location
    }
    fun readResults(resultsUpdated: Boolean) {
        if (!permitted()) { scanning = false; message = "Chybí oprávnění pro zobrazení okolních sítí."; return }
        try {
            val now = SystemClock.elapsedRealtime()
            networks = manager.scanResults.map { r ->
                WifiNetwork(r.SSID.ifBlank { "(skrytá síť)" }, r.BSSID ?: "Neznámá MAC", r.frequency, r.level,
                    r.capabilities ?: "Neuvedeno", when (r.channelWidth) {
                        ScanResult.CHANNEL_WIDTH_20MHZ -> "20 MHz"
                        ScanResult.CHANNEL_WIDTH_40MHZ -> "40 MHz"
                        ScanResult.CHANNEL_WIDTH_80MHZ -> "80 MHz"
                        ScanResult.CHANNEL_WIDTH_160MHZ -> "160 MHz"
                        else -> "Neuvedeno"
                    }, ((now - r.timestamp / 1000L).coerceAtLeast(0L) / 1000L))
            }.sortedByDescending { it.rssi }
            if (resultsUpdated && networks.isNotEmpty() && !privacyMode) {
                runCatching {
                    MarkdownVault.saveWifiScan(
                        context,
                        networks.map { n -> MarkdownVault.WifiReportEntry(n.ssid, n.bssid, n.frequency, n.rssi, n.capabilities, n.channelWidth, n.ageSeconds) },
                        confirmedFresh = true
                    )
                }.onFailure { message = "Sken proběhl, ale report se nepodařilo uložit: ${it.message}" }
            }
            message = when {
                networks.isEmpty() -> "Android nevrátil žádné sítě. Ověř Wi-Fi, zapnutí polohových služeb a podporu telefonu."
                resultsUpdated -> "Android oznámil nové výsledky. Nalezeno " + networks.size + " sítí."
                else -> "Zobrazuji dostupné výsledky z mezipaměti. Nový sken nebyl systémem potvrzen."
            }
            if (resultsUpdated) lastScan = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        } catch (_: SecurityException) { message = "Android zamítl přístup k výsledkům skenu." }
        scanning = false
    }
    fun beginScan() {
        if (!manager.isWifiEnabled) {
            scanning = false
            message = "Wi-Fi je vypnutá. Zapni ji v nastavení telefonu."
            return
        }
        locationEnabled = Build.VERSION.SDK_INT < 28 || locationManager.isLocationEnabled
        if (!locationEnabled) {
            scanning = false
            message = "Polohové služby jsou vypnuté. Zapni je tlačítkem níže a potom sken zopakuj."
            return
        }
        scanning = true
        message = "Požadavek na sken byl předán Androidu…"
        val started = try { manager.startScan() } catch (_: SecurityException) { false }
        if (!started) {
            scanning = false
            readResults(false)
            message = "Android nový sken odmítl nebo omezil (často kvůli systémovému limitu). Zobrazuji případné uložené výsledky; zkus to znovu za chvíli."
        } else {
            scope.launch {
                delay(12000)
                if (scanning) readResults(false)
            }
        }
    }

    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val ok = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        if (ok) beginScan()
        else message = "Bez oprávnění polohy Android seznam okolních Wi-Fi sítí neposkytne."
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { readResults(i?.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false) == true) }
        }
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") context.registerReceiver(receiver, filter)
        onDispose { try { context.unregisterReceiver(receiver) } catch (_: Exception) { } }
    }
    val visible = networks.filter { network ->
        (bandFilter == "Vše" || network.band == bandFilter) &&
            (search.isBlank() || network.ssid.contains(search, true) || network.bssid.contains(search, true))
    }

    Scaffold(
        containerColor = Color(0xFF070B12),
        topBar = {
            Surface(color = Color(0xFF0A111D), shadowElevation = 8.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Surface(shape = RoundedCornerShape(15.dp), color = Color(0xFF102E31)) {
                            Text("RH", Modifier.padding(horizontal = 13.dp, vertical = 10.dp), color = Color(0xFF79F2D0), fontWeight = FontWeight.Black, fontSize = 18.sp)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("RABBIT HOLLOW", fontWeight = FontWeight.Black, letterSpacing = 2.sp, style = MaterialTheme.typography.titleMedium)
                            Text("NETWORK INTELLIGENCE", color = Color(0xFF79F2D0), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.5.sp)
                        }
                        Surface(shape = RoundedCornerShape(50), color = if (privacyMode) Color(0xFF18372D) else Color(0xFF382D1C)) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                androidx.compose.foundation.Canvas(Modifier.size(7.dp)) { drawCircle(if (privacyMode) Color(0xFF78E6A5) else Color(0xFFFFC36B)) }
                                Text(if (privacyMode) "STEALTH" else "STANDARD", color = if (privacyMode) Color(0xFF9BEFBA) else Color(0xFFFFD28B), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                            }
                        }
                    }
                    Text(when (selectedTab) { 7 -> "COMMAND CENTER / PŘEHLED"; 0 -> "WIRELESS INTELLIGENCE"; 1 -> "LOCAL NETWORK DISCOVERY"; 2 -> "BLUETOOTH INTELLIGENCE"; 3 -> "TOOLS & CONFIGURATION"; 4 -> "PRIVACY CONTROL"; 5 -> "SPATIAL NETWORK VIEW"; 6 -> "PCAP FORENSICS"; else -> "DOCUMENTATION" }, Modifier.padding(start = 2.dp, top = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.35.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF0B1420), tonalElevation = 0.dp) {
                val navColors = NavigationBarItemDefaults.colors(selectedIconColor = Color(0xFF071A1B), selectedTextColor = Color(0xFF79F2D0), indicatorColor = Color(0xFF79F2D0), unselectedIconColor = Color(0xFF8293A8), unselectedTextColor = Color(0xFF8293A8))
                NavigationBarItem(selectedTab == 7, { selectedTab = 7 }, icon = { Text("⌂", fontSize = 22.sp) }, label = { Text("Přehled") }, colors = navColors)
                NavigationBarItem(selectedTab == 0, { selectedTab = 0 }, icon = { Text("⌁", fontSize = 21.sp) }, label = { Text("Wi-Fi") }, colors = navColors)
                NavigationBarItem(selectedTab == 1, { selectedTab = 1 }, icon = { Text("⌖", fontSize = 21.sp) }, label = { Text("LAN") }, colors = navColors)
                NavigationBarItem(selectedTab == 2, { selectedTab = 2 }, icon = { Text("ᛒ", fontSize = 20.sp) }, label = { Text("BLE") }, colors = navColors)
                NavigationBarItem(selectedTab in listOf(3, 4, 5, 6, 8), { selectedTab = 3 }, icon = { Text("◈", fontSize = 21.sp) }, label = { Text("Nástroje") }, colors = navColors)
            }
        }
    ) { padding ->
        if (selectedTab == 7) {
            CommandCenterScreen(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                wifiCount = networks.size,
                ownAddress = ownAddresses.sorted().firstOrNull() ?: "Adresa nedostupná",
                lastScan = lastScan,
                scanning = scanning,
                privacyMode = privacyMode,
                onOpenWifi = { selectedTab = 0 },
                onOpenLan = { selectedTab = 1 },
                onOpenBluetooth = { selectedTab = 2 },
                onOpenPcap = { selectedTab = 6 },
                onOpenPrivacy = { selectedTab = 4 },
                onOpenMap = { selectedTab = 5 },
                onOpenGuide = { selectedTab = 8 }
            )
        } else if (selectedTab == 3) {
            ToolsHubScreen(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                privacyMode = privacyMode,
                onPrivacy = { selectedTab = 4 },
                onPcap = { selectedTab = 6 },
                onMap = { selectedTab = 5 },
                onGuide = { selectedTab = 8 }
            )
        } else if (selectedTab == 8) {
            Guide(Modifier.fillMaxSize().padding(padding).padding(16.dp))
        } else if (selectedTab == 0) {
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp)) {
                item {
                    ElevatedCard(
                        colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF101D2C))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("FIELD INTELLIGENCE  /  01", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                    Text("Spektrum v dosahu.", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                                    Text("Bezdrátová situace v okolí zařízení.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                                SignalRadar(active = scanning, modifier = Modifier.size(142.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                FilterChip(selected = bandFilter == "Vše", onClick = { bandFilter = "Vše" }, label = { Text("Vše (${networks.size})") })
                                FilterChip(selected = bandFilter == "2,4 GHz", onClick = { bandFilter = "2,4 GHz" }, label = { Text("2,4") })
                                FilterChip(selected = bandFilter == "5 GHz", onClick = { bandFilter = "5 GHz" }, label = { Text("5") })
                                FilterChip(selected = bandFilter == "6 GHz", onClick = { bandFilter = "6 GHz" }, label = { Text("6") })
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column { Text(networks.size.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary); Text("ACCESS POINTS", style = MaterialTheme.typography.labelSmall, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                Column(horizontalAlignment = Alignment.End) { Text(if (scanning) "SCANNING" else lastScan, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold); Text("LAST UPDATE", style = MaterialTheme.typography.labelSmall, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
                item {
                    ElevatedCard(colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF151D2D))) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("IP", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.ExtraBold)
                            Column(Modifier.weight(1f)) {
                                Text("DEVICE INTERFACE", fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.primary)
                                Text(ownAddresses.sorted().firstOrNull() ?: "Adresa nedostupná", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { ownAddresses = LocalAddressExclusion.currentAddresses(context) }) { Text("Obnovit") }
                        }
                    }
                }
                item {
                    ElevatedCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Wi-Fi discovery", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.3.sp)
                            Text("Data poskytuje přímo Wi-Fi rozhraní Androidu. Bez simulovaných zařízení.")
                            Button(enabled = !scanning, modifier = Modifier.fillMaxWidth(), onClick = {
                                if (!permitted()) {
                                    permissionRequest.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
                                } else beginScan()
                            }) { Text(if (scanning) "Probíhá skenování…" else "⌕  Spustit Wi-Fi sken") }
                            if (!locationEnabled) {
                                Surface(color = Color(0xFF3A2B20), shape = RoundedCornerShape(14.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Je potřeba zapnout polohové služby", color = Color(0xFFFFC58A), fontWeight = FontWeight.Bold)
                                        Text("Android bez nich neposkytne seznam okolních Wi-Fi sítí. Aplikace polohu nepoužívá k určování tvé pozice.", style = MaterialTheme.typography.bodySmall)
                                        Text("Zapni polohové služby v systémovém panelu Androidu a vrať se sem. Aplikace tě nepřesměruje do jiné obrazovky.", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            if (scanning) ScanActivityIndicator("WI-FI DISCOVERY", "Čekám na potvrzení výsledků od systému Android…")
                            Text(message, style = MaterialTheme.typography.bodySmall)
                            Text("Poslední sken: " + lastScan, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                item { OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Filtrovat SSID nebo BSSID") }, singleLine = true) }
                item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("DETECTED ACCESS POINTS", fontWeight = FontWeight.Bold, letterSpacing = 1.sp); Text(visible.size.toString() + " / " + networks.size, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                } }
                items(visible, key = { it.bssid + it.frequency }) { WifiCard(it, context) }
                if (visible.isEmpty()) item { Text("Zatím žádné výsledky") }
                item { Text("Android omezuje četnost skenů. Skryté sítě nebo kanály nepodporované telefonem se nemusí zobrazit.", style = MaterialTheme.typography.bodySmall) }
            }
        } else if (selectedTab == 1) {
            LanDevicesScreen(context, Modifier.fillMaxSize().padding(padding).padding(16.dp))
        } else if (selectedTab == 2) {
            BluetoothScreen(context, Modifier.fillMaxSize().padding(padding).padding(16.dp))
        } else if (selectedTab == 3) {
            Guide(Modifier.fillMaxSize().padding(padding).padding(16.dp))
        } else if (selectedTab == 4) {
            PrivacySettingsScreen(Modifier.fillMaxSize().padding(padding).padding(16.dp), privacyMode) {
                privacyMode = it
                context.getSharedPreferences("privacy", Context.MODE_PRIVATE).edit().putBoolean("stealth_mode", it).apply()
            }
        } else if (selectedTab == 5) {
            NetworkModel3DScreen(networks, Modifier.fillMaxSize().padding(padding))
        } else {
            PcapAnalysisScreen(
                Modifier.fillMaxSize().padding(padding).padding(16.dp),
                pcapFileName, pcapStatus, pcapAnalysis,
                onImport = { pcapPicker.launch(arrayOf("application/vnd.tcpdump.pcap", "application/x-pcap", "application/octet-stream", "*/*")) }
            )
        }
    }
}




@Composable
private fun CommandCenterScreen(
    modifier: Modifier, wifiCount: Int, ownAddress: String, lastScan: String, scanning: Boolean, privacyMode: Boolean,
    onOpenWifi: () -> Unit, onOpenLan: () -> Unit, onOpenBluetooth: () -> Unit, onOpenPcap: () -> Unit,
    onOpenPrivacy: () -> Unit, onOpenMap: () -> Unit, onOpenGuide: () -> Unit
) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 16.dp, bottom = 26.dp)) {
        item {
            ElevatedCard(shape = RoundedCornerShape(28.dp), colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF10212C))) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("FIELD OPERATIONS / 2026", color = Color(0xFF79F2D0), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                            Text("Všechno pod kontrolou.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, lineHeight = 34.sp)
                            Text("Lokální přehled bez cloudového účtu a bez reklamních SDK.", color = Color(0xFFB2C2CE), style = MaterialTheme.typography.bodySmall)
                        }
                        SignalRadar(active = scanning, modifier = Modifier.size(112.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DashboardMetric("WI-FI AP", wifiCount.toString(), Modifier.weight(1f))
                        DashboardMetric("LAST SCAN", lastScan, Modifier.weight(1f))
                    }
                    Surface(shape = RoundedCornerShape(15.dp), color = Color(0xFF0B1720)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("⌁", color = Color(0xFF79F2D0), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Column(Modifier.weight(1f)) {
                                Text("ZAŘÍZENÍ / LOKÁLNÍ ROZHRANÍ", color = Color(0xFF79F2D0), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                                Text(ownAddress, style = MaterialTheme.typography.bodySmall)
                            }
                            Text("LOCAL", color = Color(0xFF93A8B9), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("INTELLIGENCE MODULES", color = Color(0xFF79F2D0), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                Text("Vyber pracovní prostor", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            }
        }
        item { DashboardModuleCard("01", "Wi-Fi Intelligence", "Spektrum, AP, RSSI, kanály a zabezpečení", "⌁", Color(0xFF63E5D0), onOpenWifi) }
        item { DashboardModuleCard("02", "LAN Discovery", "Zařízení, služby, inventář a audit portů", "⌖", Color(0xFF8FAEFF), onOpenLan) }
        item { DashboardModuleCard("03", "Bluetooth Intelligence", "BLE zařízení, GATT služby a charakteristiky", "ᛒ", Color(0xFFC0A3FF), onOpenBluetooth) }
        item { DashboardModuleCard("04", "PCAP Forensics", "Offline analýza PCAP a PCAPNG záznamů", "▤", Color(0xFFFFC078), onOpenPcap) }
        item {
            ElevatedCard(shape = RoundedCornerShape(22.dp), colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF121D29))) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("◈", color = if (privacyMode) Color(0xFF83E9A9) else Color(0xFFFFC078), fontSize = 22.sp)
                        Column(Modifier.weight(1f)) {
                            Text("STEALTH / PRIVACY", fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
                            Text(if (privacyMode) "Minimalizace lokálních záznamů je zapnutá." else "Standardní režim ukládání reportů.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = onOpenPrivacy) { Text("Nastavit") }
                    }
                    Text("Režim omezuje ukládání dat aplikací. Nezajišťuje neviditelnost vůči routeru, operátorovi, Bluetooth skenerům ani Androidu.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onOpenMap, modifier = Modifier.weight(1f)) { Text("◉  3D mapa") }
                OutlinedButton(onClick = onOpenGuide, modifier = Modifier.weight(1f)) { Text("ⓘ  Návod") }
            }
        }
        item { Text("RABBIT HOLLOW  •  LOCAL-FIRST  •  ANDROID", modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 1.sp) }
    }
}

@Composable
private fun DashboardMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = Color(0xFF0B1720)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, color = Color(0xFF93A8B9), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.sp)
            Text(value, color = Color(0xFF79F2D0), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

@Composable
private fun DashboardModuleCard(number: String, title: String, description: String, glyph: String, accent: Color, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, shape = RoundedCornerShape(21.dp), colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF111B27))) {
        Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            Surface(shape = RoundedCornerShape(15.dp), color = accent.copy(alpha = 0.13f)) {
                Text(glyph, Modifier.padding(horizontal = 15.dp, vertical = 13.dp), color = accent, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(number + " / MODULE", color = accent, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", color = accent, fontSize = 30.sp, fontWeight = FontWeight.Light)
        }
    }
}

@Composable
private fun ToolsHubScreen(modifier: Modifier, privacyMode: Boolean, onPrivacy: () -> Unit, onPcap: () -> Unit, onMap: () -> Unit, onGuide: () -> Unit) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("TOOLS & CONTROL", color = Color(0xFF79F2D0), style = MaterialTheme.typography.labelSmall, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
            Text("Nástroje a nastavení", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
            Text("Doplňkové pracovní prostory RabbitHollow.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { DashboardModuleCard("A", "Stealth / Privacy", if (privacyMode) "Aktivní – omezené ukládání reportů" else "Vypnuto – standardní ukládání", "◈", Color(0xFF83E9A9), onPrivacy) }
        item { DashboardModuleCard("B", "PCAP Forensics", "Offline analýza zachycených souborů", "▤", Color(0xFFFFC078), onPcap) }
        item { DashboardModuleCard("C", "3D Network View", "Prostorová vizualizace nalezených AP", "◉", Color(0xFF8FAEFF), onMap) }
        item { DashboardModuleCard("D", "Dokumentace", "Návod, limity a bezpečné použití", "ⓘ", Color(0xFFC0A3FF), onGuide) }
    }
}

@Composable
private fun PcapAnalysisScreen(
    modifier: Modifier,
    fileName: String,
    status: String,
    analysis: PcapAnalysis?,
    onImport: () -> Unit
) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            ElevatedCard(colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF101D2C))) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("PCAP FORENSICS", color = Color(0xFF65E0D0), fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text("Offline analýza paketových záznamů", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Importuj PCAP nebo PCAPNG. Obsah se zpracuje lokálně v telefonu; aplikace neodesílá zachycená data na server.")
                    Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Vybrat PCAP / PCAPNG") }
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (fileName.isNotBlank()) Text("Soubor: $fileName", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (analysis != null) {
            item {
                ElevatedCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("PŘEHLED ZÁZNAMU", fontWeight = FontWeight.Bold, color = Color(0xFF65E0D0))
                        Text(analysis.format + " • " + analysis.packets + " paketů", style = MaterialTheme.typography.titleLarge)
                        Text("Zpracováno: " + analysis.capturedBytes + " B")
                        Text("IPv4: \${analysis.ipv4} • IPv6: \${analysis.ipv6} • ARP: \${analysis.arp}")
                        Text("TCP: \${analysis.tcp} • UDP: \${analysis.udp} • ICMP: \${analysis.icmp}")
                        Text("Neúplné / oříznuté: \${analysis.truncated}")
                    }
                }
            }
            if (analysis.warnings.isNotEmpty()) item {
                ElevatedCard { Column(Modifier.padding(14.dp)) {
                    Text("Upozornění", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    analysis.warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                } }
            }
            item { Text("Nejaktivnější koncové body", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            items(analysis.endpoints) { endpoint ->
                ElevatedCard { Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) { Text(endpoint.address, fontWeight = FontWeight.SemiBold); Text("\${endpoint.bytes} B", style = MaterialTheme.typography.labelSmall) }
                    Text("\${endpoint.packets} paketů", color = MaterialTheme.colorScheme.primary)
                } }
            }
            item { Text("Nejčastější porty", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            items(analysis.ports) { port ->
                ElevatedCard { Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("\${port.protocol} / \${port.port}", fontWeight = FontWeight.SemiBold)
                    Text("\${port.packets} výskytů")
                } }
            }
            item { Text("Analýza zpracovává síťové hlavičky a metadata. Nezobrazuje obsah aplikačních payloadů ani automaticky neurčuje škodlivost komunikace.", style = MaterialTheme.typography.bodySmall) }
        }
    }
}


@Composable
private fun NetworkModel3DScreen(networks: List<WifiNetwork>, modifier: Modifier = Modifier) {
    var yaw by remember { mutableFloatStateOf(-0.45f) }
    var pitch by remember { mutableFloatStateOf(0.32f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var selected by remember { mutableIntStateOf(-1) }
    val accent = Color(0xFF67DDF2)
    val nodes = remember(networks) {
        networks.take(18).mapIndexed { index, network ->
            val angle = index * 2.3999632
            val ring = 0.48f + (index % 3) * 0.13f
            val height = (((index * 37) % 11) - 5) / 12f
            Triple(network, kotlin.math.cos(angle).toFloat() * ring, height).let {
                Triple(it.first, it.second, kotlin.math.sin(angle).toFloat() * ring)
            }
        }
    }

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            ElevatedCard(colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF101D2C))) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("NETWORK SPATIAL VIEW  /  3D", color = accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text("Prostorová mapa okolí", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                    Text("Interaktivní 3D projekce skutečně nalezených přístupových bodů Wi-Fi. Nejde o mapu připojených klientů.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            ElevatedCard(colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF0B1422))) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.foundation.Canvas(
                        Modifier.fillMaxWidth().height(330.dp)
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    yaw += pan.x * 0.008f
                                    pitch = (pitch + pan.y * 0.006f).coerceIn(-1.15f, 1.15f)
                                    zoom = (zoom * gestureZoom).coerceIn(0.65f, 1.8f)
                                }
                            }
                    ) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val baseRadius = size.minDimension * 0.34f * zoom
                        fun project(x: Float, y: Float, z: Float): Pair<Offset, Float> {
                            val cy = kotlin.math.cos(yaw); val sy = kotlin.math.sin(yaw)
                            val cp = kotlin.math.cos(pitch); val sp = kotlin.math.sin(pitch)
                            val rx = x * cy - z * sy
                            val rz = x * sy + z * cy
                            val ry = y * cp - rz * sp
                            val depth = y * sp + rz * cp
                            val perspective = 1f / (1f + depth * 0.30f)
                            return Offset(center.x + rx * baseRadius * perspective, center.y + ry * baseRadius * perspective) to perspective
                        }
                        val grid = Color(0xFF234456)
                        for (ring in 1..3) {
                            val r = ring / 3f
                            val points = (0..96).map { i ->
                                val a = i * Math.PI * 2 / 96
                                project(kotlin.math.cos(a).toFloat() * r, 0f, kotlin.math.sin(a).toFloat() * r).first
                            }
                            for (i in 0 until points.lastIndex) drawLine(grid.copy(alpha = 0.72f), points[i], points[i + 1], 1.dp.toPx())
                        }
                        for (longitude in 0 until 6) {
                            val a = longitude * Math.PI / 6
                            val points = (0..48).map { i ->
                                val p = -Math.PI / 2 + i * Math.PI / 48
                                project((kotlin.math.cos(p) * kotlin.math.cos(a)).toFloat(), kotlin.math.sin(p).toFloat(), (kotlin.math.cos(p) * kotlin.math.sin(a)).toFloat()).first
                            }
                            for (i in 0 until points.lastIndex) drawLine(grid.copy(alpha = 0.5f), points[i], points[i + 1], 1.dp.toPx())
                        }
                        val origin = project(0f, 0f, 0f).first
                        drawCircle(Color(0xFF8BA8FF).copy(alpha = 0.12f), baseRadius * 0.16f, origin)
                        drawCircle(Color(0xFF8BA8FF), 7.dp.toPx(), origin)
                        drawCircle(Color.White, 2.dp.toPx(), origin)
                        nodes.forEachIndexed { index, item ->
                            val angle = index * 2.3999632
                            val radius = 0.48f + (index % 3) * 0.13f
                            val x = kotlin.math.cos(angle).toFloat() * radius
                            val z = kotlin.math.sin(angle).toFloat() * radius
                            val y = (((index * 37) % 11) - 5) / 12f
                            val (point, perspective) = project(x, y, z)
                            val nodeColor = when {
                                item.first.rssi >= -60 -> Color(0xFF65E0D0)
                                item.first.rssi >= -75 -> Color(0xFF8BA8FF)
                                else -> Color(0xFFFFB86B)
                            }
                            drawLine(nodeColor.copy(alpha = 0.24f), origin, point, 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 7f)))
                            drawCircle(nodeColor.copy(alpha = 0.16f), (13.dp.toPx() * perspective), point)
                            drawCircle(nodeColor, (4.5.dp.toPx() * perspective), point)
                            if (selected == index) drawCircle(Color.White, 9.dp.toPx(), point, style = Stroke(1.5.dp.toPx()))
                        }
                        drawCircle(accent.copy(alpha = 0.7f), baseRadius * 1.04f, center, style = Stroke(1.dp.toPx()))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("PŘETAŽENÍM OTÁČÍŠ  •  GESTEM MĚNÍŠ ZOOM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { yaw = -0.45f; pitch = 0.32f; zoom = 1f; selected = -1 }) { Text("Reset") }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ElevatedCard(Modifier.weight(1f)) { Column(Modifier.padding(14.dp)) {
                    Text(networks.size.toString(), style = MaterialTheme.typography.headlineMedium, color = accent, fontWeight = FontWeight.Bold)
                    Text("Nalezené AP", style = MaterialTheme.typography.labelSmall)
                } }
                ElevatedCard(Modifier.weight(1f)) { Column(Modifier.padding(14.dp)) {
                    Text(networks.count { it.rssi >= -67 }.toString(), style = MaterialTheme.typography.headlineMedium, color = Color(0xFF65E0D0), fontWeight = FontWeight.Bold)
                    Text("Silný signál", style = MaterialTheme.typography.labelSmall)
                } }
                ElevatedCard(Modifier.weight(1f)) { Column(Modifier.padding(14.dp)) {
                    Text(networks.map { it.band }.distinct().size.toString(), style = MaterialTheme.typography.headlineMedium, color = Color(0xFF8BA8FF), fontWeight = FontWeight.Bold)
                    Text("Pásma", style = MaterialTheme.typography.labelSmall)
                } }
            }
        }
        item {
            Text("OKOLNÍ PŘÍSTUPOVÉ BODY", fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = accent)
        }
        if (networks.isEmpty()) {
            item {
                ElevatedCard { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Model zatím nemá živá data", fontWeight = FontWeight.Bold)
                    Text("Nejdřív spusť Wi-Fi sken. 3D scéna zobrazí pouze přístupové body skutečně vrácené systémem Android.", style = MaterialTheme.typography.bodySmall)
                } }
            }
        } else {
            items(networks.take(18), key = { it.bssid + it.frequency }) { network ->
                ElevatedCard {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(shape = RoundedCornerShape(10.dp), color = Color(0xFF173244)) {
                            Text("AP", Modifier.padding(horizontal = 10.dp, vertical = 9.dp), color = accent, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(network.ssid, fontWeight = FontWeight.SemiBold)
                            Text("${network.band}  •  CH ${frequencyChannel(network.frequency)}  •  ${network.bssid}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${network.rssi} dBm", fontWeight = FontWeight.Bold, color = if (network.rssi >= -67) Color(0xFF65E0D0) else Color(0xFF8BA8FF))
                    }
                }
            }
        }
        item {
            Text("Poznámka: poloha bodů v prostoru je vizualizační rozmístění, nikoli skutečné fyzické souřadnice AP. RSSI je měřená hodnota; vzdálenost a poloha se z ní spolehlivě určit nedají.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SignalRadar(active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "radar-sweep")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(animation = tween(if (active) 1400 else 4200, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "radar-angle"
    )
    androidx.compose.foundation.Canvas(modifier) {
        val center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.45f
        val ringColor = Color(0xFF28515A)
        for (factor in listOf(0.33f, 0.66f, 1f)) {
            drawCircle(ringColor, radius * factor, center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
        }
        drawLine(ringColor.copy(alpha = 0.65f), androidx.compose.ui.geometry.Offset(center.x - radius, center.y), androidx.compose.ui.geometry.Offset(center.x + radius, center.y), 1.dp.toPx())
        drawLine(ringColor.copy(alpha = 0.65f), androidx.compose.ui.geometry.Offset(center.x, center.y - radius), androidx.compose.ui.geometry.Offset(center.x, center.y + radius), 1.dp.toPx())
        val radians = Math.toRadians(angle.toDouble())
        val end = androidx.compose.ui.geometry.Offset(center.x + kotlin.math.cos(radians).toFloat() * radius, center.y + kotlin.math.sin(radians).toFloat() * radius)
        drawLine(Color(0xFF65E0D0).copy(alpha = if (active) 0.95f else 0.5f), center, end, 2.dp.toPx())
        drawCircle(Color(0xFF65E0D0), 4.dp.toPx(), center)
        drawCircle(Color(0xFF65E0D0).copy(alpha = 0.18f), radius, center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 7.dp.toPx()))
    }
}

@Composable
private fun WifiCard(n: WifiNetwork, context: Context) {
    var detailsOpen by remember { mutableStateOf(false) }
    var alias by remember { mutableStateOf(context.getSharedPreferences("wifi_inventory", Context.MODE_PRIVATE).getString(n.bssid, "") ?: "") }
    var notes by remember { mutableStateOf(context.getSharedPreferences("wifi_inventory", Context.MODE_PRIVATE).getString(n.bssid + "_notes", "") ?: "") }
    var favorite by remember { mutableStateOf(context.getSharedPreferences("wifi_inventory", Context.MODE_PRIVATE).getBoolean(n.bssid + "_favorite", false)) }
    ElevatedCard(onClick = { detailsOpen = true }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(alias.ifBlank { n.ssid }, fontWeight = FontWeight.SemiBold); if (alias.isNotBlank()) Text(n.ssid, style = MaterialTheme.typography.labelSmall); Text(n.bssid, style = MaterialTheme.typography.labelSmall) }
                if (favorite) Text("★", color = Color(0xFFFFC857), fontSize = 18.sp)
                Text(n.rssi.toString() + " dBm", fontWeight = FontWeight.Bold)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(progress = { n.signalPercent / 100f }, Modifier.weight(1f))
                Spacer(Modifier.width(8.dp)); Text(n.signalPercent.toString() + " %", style = MaterialTheme.typography.labelSmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Signál: " + n.signalLabel, style = MaterialTheme.typography.bodySmall); Text(n.band, style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column { Text("Zabezpečení", style = MaterialTheme.typography.labelSmall); Text(security(n.capabilities), fontWeight = FontWeight.Bold) }
                Column(horizontalAlignment = Alignment.End) { Text("Kanál / šířka", style = MaterialTheme.typography.labelSmall); Text(frequencyChannel(n.frequency) + " / " + n.channelWidth) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Frekvence", style = MaterialTheme.typography.labelSmall)
                Text(n.frequency.toString() + " MHz", style = MaterialTheme.typography.labelSmall)
            }
            Text("BSSID  ${n.bssid}", style = MaterialTheme.typography.labelSmall)
            Text("Stáří výsledku: ${n.ageSeconds} s", style = MaterialTheme.typography.labelSmall)
            OutlinedButton(onClick = { detailsOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("Otevřít interní detail") }
        }
    }
    if (detailsOpen) {
        AlertDialog(onDismissRequest = { detailsOpen = false }, title = { Text(alias.ifBlank { n.ssid }) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("BSSID: " + n.bssid)
                Text("Zabezpečení: " + security(n.capabilities))
                when {
                    n.capabilities.contains("WEP", true) -> Text("RIZIKO: WEP je zastaralé a neposkytuje moderní ochranu. Doporučení: WPA2-AES nebo WPA3.", color = Color(0xFFFF7777))
                    !n.capabilities.contains("WPA", true) && n.capabilities.contains("ESS", true) -> Text("RIZIKO: přístupový bod neoznamuje WPA zabezpečení. Přenos přes Wi-Fi může být nešifrovaný.", color = Color(0xFFFF7777))
                    n.capabilities.contains("WPA2", true) && !n.capabilities.contains("WPA3", true) -> Text("Poznámka: WPA2 je běžné zabezpečení. Pokud zařízení podporují WPA3, zvaž jeho zapnutí.", color = Color(0xFFFFC477))
                }
                Text("Pásmo: " + n.band + " • kanál " + frequencyChannel(n.frequency))
                Text("Frekvence: " + n.frequency + " MHz • šířka " + n.channelWidth)
                Text("Signál: " + n.rssi + " dBm • " + n.signalLabel)
                OutlinedTextField(value = alias, onValueChange = { alias = it.take(80) }, label = { Text("Vlastní název") }, singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it.take(500) }, label = { Text("Poznámky") }, minLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = favorite, onCheckedChange = { favorite = it }); Text("Oblíbená síť") }
            }
        }, confirmButton = { TextButton(onClick = {
            context.getSharedPreferences("wifi_inventory", Context.MODE_PRIVATE).edit().putString(n.bssid, alias).putString(n.bssid + "_notes", notes).putBoolean(n.bssid + "_favorite", favorite).apply()
            detailsOpen = false
        }) { Text("Uložit do inventáře") } }, dismissButton = { TextButton(onClick = { detailsOpen = false }) { Text("Zavřít") } })
    }
}
private fun frequencyChannel(f: Int): String = when (f) {
    in 2412..2472 -> ((f - 2407) / 5).toString()
    2484 -> "14"
    in 5000..5895 -> ((f - 5000) / 5).toString()
    in 5955..7115 -> ((f - 5950) / 5).toString()
    else -> "?"
}
private fun security(s: String): String = when {
    s.contains("WPA3", true) -> "WPA3"
    s.contains("WPA2", true) -> "WPA2"
    s.contains("WPA", true) -> "WPA"
    s.contains("WEP", true) -> "WEP – zastaralé"
    s.contains("ESS", true) -> "Otevřená / bez uvedeného zabezpečení"
    else -> s
}

@Composable
private fun Guide(modifier: Modifier) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Podrobný návod", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item { GuideSection("1. Spuštění skenu", "Zapni Wi-Fi v nastavení telefonu. Otevři kartu Wi-Fi okolí a stiskni Skenovat okolní Wi-Fi. Při prvním spuštění povol systémová oprávnění. Aplikace zobrazí pouze výsledky, které vrátí Wi-Fi čip a Android.") }
        item { GuideSection("2. Síla signálu RSSI", "RSSI se měří v dBm a je záporné číslo. Čím blíže nule, tím silnější signál. Orientačně: −50 dBm a lepší výborný, −51 až −60 velmi dobrý, −61 až −67 dobrý, −68 až −75 slabší a pod −75 slabý. Zdi, rušení a anténa telefonu měření ovlivňují.") }
                item { GuideSection("3. Pásma", "2,4 GHz má obvykle delší dosah, ale více rušení. 5 GHz nabízí vyšší kapacitu na kratší vzdálenost. 6 GHz vyžaduje kompatibilní telefon i router. Kanál je odvozen z frekvence, kterou nahlásil Android.") }
        item { GuideSection("4. Zabezpečení", "Aplikace čte bezpečnostní schopnosti oznámené přístupovým bodem. WPA3 je preferované, WPA2 běžné, WEP zastaralé a otevřená síť nemá Wi-Fi šifrování. Aplikace neověřuje sílu hesla ani zranitelnost routeru.") }
        item { GuideSection("5. Proč některé sítě chybí", "Android omezuje četnost skenů kvůli baterii a soukromí. Výsledky mohou být starší, skryté SSID se zobrazí bez názvu a dostupná pásma závisí na telefonu a regionálních pravidlech. Zkus sken zopakovat později.") }
        item { GuideSection("6. Oprávnění a soukromí", "Android vyžaduje pro seznam okolních Wi-Fi sítí oprávnění polohy; novější verze mohou požadovat také zařízení v okolí. Aplikace tato oprávnění používá pro sken a výsledky neposílá na server.") }
        item { GuideSection("7. Bluetooth Low Energy a GATT", "Karta Bluetooth vyhledává BLE reklamní pakety. V detailu zařízení lze uložit vlastní název, poznámku a oblíbené zařízení. Tlačítko Připojit zahájí uživatelem vyžádané GATT spojení; aplikace zobrazí služby a charakteristiky a dovolí explicitně číst pouze charakteristiky s vlastností READ. Automaticky nic nezapisuje. Některá zařízení vyžadují párování nebo připojení odmítnou.") }
        item { GuideSection("8. Offline PCAP / PCAPNG", "Na kartě PCAP vyber soubor PCAP nebo PCAPNG. Analýza probíhá lokálně: zobrazí počty paketů, protokolů, IP koncových bodů a portů. Podporován je klasický PCAP a základní bloky PCAPNG. Vstup je omezen na 64 MiB a 250 000 paketů. Aplikace neodesílá záznam do cloudu a nezobrazuje aplikační payloady.") }
        item { GuideSection("9. Indikátory činnosti", "Během Wi-Fi, LAN a Bluetooth skenování aplikace zobrazuje vlastní pulzující stavový panel a průběh činnosti. Android však může skenování omezit nebo odmítnout; stav aplikace proto vždy doplňuje textové vysvětlení.") }
        item { GuideSection("10. Bezpečné použití", "Používej diagnostiku jen ve vlastní síti nebo s výslovným souhlasem jejího provozovatele. Aplikace neprolamuje hesla, neodpojuje cizí klienty a nepáruje neznámá Bluetooth zařízení.") }
        item { GuideSection("Změny verze 0.10.0", "Přidán interní BLE GATT prohlížeč se čtením vybraných READ charakteristik. Přidána offline analýza PCAP a PCAPNG. LAN JSON a CSV export se ukládá do interního úložiště bez share sheetu. Wi-Fi a BLE detaily podporují vlastní názvy, poznámky a oblíbené položky. Doplněn heuristický audit pozorovaných LAN portů.") }
        item { GuideSection("Limity aktualizací", "Aplikace zobrazuje verzi 0.10.0. Automatické stažení aktualizace z privátního GitHub repozitáře není aktivní: APK nemůže bezpečně přistupovat k privátním GitHub artefaktům bez uživatelské autentizace. Instalaci nové verze navíc musí potvrdit Android systémovým instalačním dialogem.") }
        item { Text("RabbitHollow Network Intelligence • Česká dokumentace • Verze 0.10.0", style = MaterialTheme.typography.labelSmall) }
    }
}
@Composable
private fun GuideSection(title: String, body: String) {
    ElevatedCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(body)
    } }
}


@Composable
private fun LanDevicesScreen(context: Context, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<DiscoveredDevice>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var subnet by remember { mutableStateOf("Zatím nezjištěna") }
    var gateway by remember { mutableStateOf<String?>(null) }
    var own by remember { mutableStateOf<Set<String>>(LocalAddressExclusion.currentAddresses(context)) }
    var status by remember { mutableStateOf("Skenuje se pouze aktivní lokální IPv4 podsíť. Vlastní IP telefonu je vynechána.") }
    var lastReport by remember { mutableStateOf("Zatím nebyl vytvořen žádný report.") }
    var exportStatus by remember { mutableStateOf("Exporty zůstávají v interním úložišti aplikace.") }
    var profile by remember { mutableStateOf(LanScanProfile.QUICK) }
    var filter by remember { mutableStateOf("") }
    var favoritesOnly by remember { mutableStateOf(false) }
    var inventoryRefresh by remember { mutableIntStateOf(0) }
    val inventory = remember(inventoryRefresh) { NetworkInventory.all(context) }
    val visibleDevices = devices.filter { device ->
        val meta = inventory[device.address] ?: InventoryMetadata()
        (!favoritesOnly || meta.favorite) && (filter.isBlank() || listOf(device.address, device.hostname, device.reverseHostname, device.netbiosName, device.advertisedName, meta.alias, DeviceClassifier.classify(device.hostname ?: device.reverseHostname ?: device.advertisedName, device.openPorts, device.serviceTypes).category).any { it?.contains(filter, true) == true })
    }.sortedWith(compareByDescending<DiscoveredDevice> { inventory[it.address]?.favorite == true }.thenBy { it.address })

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ElevatedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Objevování zařízení v síti", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Vícefázové lokální discovery: systémová dostupnost, TCP služby, mDNS / Bonjour a SSDP / UPnP. Bez rootu a bez aplikačních payloadů.")
                    Text("Vlastní IP: " + (own.sorted().joinToString() .ifBlank { "nezjištěna" }), style = MaterialTheme.typography.bodySmall)
                    Text("Rozsah: " + subnet, style = MaterialTheme.typography.bodySmall)
                    Text("Profil skenování", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = profile == LanScanProfile.QUICK, onClick = { profile = LanScanProfile.QUICK }, label = { Text("Rychlý") })
                        FilterChip(selected = profile == LanScanProfile.DEEP, onClick = { profile = LanScanProfile.DEEP }, label = { Text("Hluboký") })
                    }
                    Text(if (profile == LanScanProfile.QUICK) "19 vybraných TCP portů + mDNS/UPnP a doplňkové názvy." else "36 TCP portů + mDNS/UPnP a doplňkové názvy. Delší sken.", style = MaterialTheme.typography.labelSmall)
                    Button(
                        enabled = !scanning,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scanning = true
                            devices = emptyList()
                            progress = 0
                            total = 0
                            own = LocalAddressExclusion.currentAddresses(context)
                            status = "Zjišťuji rozsah a testuji dostupnost zařízení…"
                            scope.launch {
                                try {
                                    val result = LanDiscovery.scan(context, profile) { done, count ->
                                        progress = done
                                        total = count
                                    }
                                    devices = result.devices
                                    inventoryRefresh++
                                    own = result.ownAddresses
                                    subnet = result.subnet
                                    gateway = result.gatewayAddress
                                    val privacyEnabled = context.getSharedPreferences("privacy", Context.MODE_PRIVATE).getBoolean("stealth_mode", true)
                                    val changes = if (privacyEnabled) null else NetworkHistory.observe(context, result.devices)
                                    if (privacyEnabled) {
                                        lastReport = ""
                                        status = "Sken dokončen. Privacy Mode je aktivní; report nebyl uložen."
                                    } else {
                                        val report = MarkdownVault.saveScan(context, result)
                                        lastReport = report.relativePath
                                        status = if (devices.isEmpty()) {
                                            "Sken dokončen. Žádné zařízení neodpovědělo; report byl uložen do Markdown Vaultu."
                                        } else {
                                            "Dokončeno. Odpovědělo ${devices.size} zařízení z ${result.checkedHosts} testovaných adres. Report byl uložen."
                                        }
                                    }
                                    if (changes != null && (changes.firstSeen.isNotEmpty() || changes.returned.isNotEmpty() || changes.currentlyMissing.isNotEmpty())) {
                                        val labels = buildList {
                                            if (changes.firstSeen.isNotEmpty()) add("nová: ${changes.firstSeen.joinToString()}")
                                            if (changes.returned.isNotEmpty()) add("znovu pozorovaná: ${changes.returned.joinToString()}")
                                            if (changes.currentlyMissing.isNotEmpty()) add("nepozorovaná ve dvou skenech: ${changes.currentlyMissing.joinToString()}")
                                        }
                                        status += " Změny v síti — " + labels.joinToString("; ") + "."
                                    }
                                } catch (e: Exception) {
                                    status = e.message ?: "Sken se nepodařilo dokončit."
                                } finally {
                                    scanning = false
                                }
                            }
                        }
                    ) { Text(if (scanning) "Testuji zařízení…" else "⌕  Vyhledat zařízení v síti") }
                    if (scanning) ScanActivityIndicator("NETWORK DISCOVERY", "Prověřuji lokální adresy a dostupné služby…")
                    if (scanning && total > 0) {
                        LinearProgressIndicator(progress = { progress.toFloat() / total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                        Text("$progress / $total adres", style = MaterialTheme.typography.labelSmall)
                    } else if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(status, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text("Výsledek identifikace", fontWeight = FontWeight.Bold)
                    Text("Klasifikace vychází z hostname, TCP portů a oznámených mDNS/UPnP služeb. Jde o indicie, nikoli garantovaný model nebo výrobce.", style = MaterialTheme.typography.labelSmall)
                    val mobileCount = devices.count { DeviceClassifier.classify(it.hostname ?: it.reverseHostname ?: it.netbiosName ?: it.advertisedName, it.openPorts, it.serviceTypes).category.contains("mobilní", true) || DeviceClassifier.classify(it.hostname ?: it.reverseHostname ?: it.netbiosName ?: it.advertisedName, it.openPorts, it.serviceTypes).category.contains("Android", true) }
                    Text("Možná mobilní zařízení: $mobileCount • Ostatní / neurčená: ${devices.size - mobileCount}", style = MaterialTheme.typography.bodySmall)
                    Text("Zjištěné služby: ${devices.sumOf { it.openPorts.size }} otevřených TCP portů • ${devices.sumOf { it.serviceTypes.size }} mDNS / UPnP identifikací.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(enabled = devices.isNotEmpty(), onClick = {
                            exportStatus = runCatching {
                                val folder = java.io.File(context.filesDir, "exports").apply { mkdirs() }
                                val file = java.io.File(folder, "lan-inventory-${System.currentTimeMillis()}.json")
                                file.writeText(NetworkExport.json(context, devices, subnet), Charsets.UTF_8)
                                "JSON uložen interně: " + file.name
                            }.getOrElse { "JSON export selhal: ${it.message}" }
                        }, modifier = Modifier.weight(1f)) { Text("Uložit JSON") }
                        OutlinedButton(enabled = devices.isNotEmpty(), onClick = {
                            exportStatus = runCatching {
                                val folder = java.io.File(context.filesDir, "exports").apply { mkdirs() }
                                val file = java.io.File(folder, "lan-inventory-${System.currentTimeMillis()}.csv")
                                file.writeText(NetworkExport.csv(context, devices), Charsets.UTF_8)
                                "CSV uloženo interně: " + file.name
                            }.getOrElse { "CSV export selhal: ${it.message}" }
                        }, modifier = Modifier.weight(1f)) { Text("Uložit CSV") }
                    }
                    Text(exportStatus, style = MaterialTheme.typography.labelSmall)
                    Text("Ethical World Markdown Vault", fontWeight = FontWeight.Bold)
                    Text("Poslední report: " + lastReport, style = MaterialTheme.typography.bodySmall)
                    Text("Reporty se ukládají automaticky po každém dokončeném skenu do privátního úložiště aplikace.", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Odpovídající zařízení", fontWeight = FontWeight.Bold)
                Text(visibleDevices.size.toString() + " / " + devices.size)
            }
        }
        item {
            val grouped = devices.groupBy {
                DeviceClassifier.classify(it.hostname ?: it.reverseHostname ?: it.netbiosName ?: it.advertisedName, it.openPorts, it.serviceTypes).category
            }.toSortedMap()
            ElevatedCard {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Logická topologie segmentu", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(subnet + "  →  " + devices.size + " pozorovaných hostů", style = MaterialTheme.typography.bodySmall)
                    Text("Výchozí brána: " + (gateway ?: "Android ji neposkytl"), style = MaterialTheme.typography.bodySmall)
                    grouped.forEach { (category, members) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("• " + category, style = MaterialTheme.typography.bodySmall)
                            Text(members.size.toString(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text("Jde o logické seskupení podle indicií, nikoli o fyzickou topologii routeru nebo kabeláže.", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        item {
            OutlinedTextField(value = filter, onValueChange = { filter = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Hledat IP, hostname, NetBIOS, službu nebo vlastní název") }, singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = favoritesOnly, onClick = { favoritesOnly = !favoritesOnly }, label = { Text("Pouze oblíbená") })
                Spacer(Modifier.width(8.dp))
                Text("Oblíbená zařízení jsou řazena první", style = MaterialTheme.typography.labelSmall)
            }
        }
        items(visibleDevices, key = { it.address }) { device ->
            var alias by remember(device.address, inventoryRefresh) { mutableStateOf(inventory[device.address]?.alias.orEmpty()) }
            var notes by remember(device.address, inventoryRefresh) { mutableStateOf(inventory[device.address]?.notes.orEmpty()) }
            var favorite by remember(device.address, inventoryRefresh) { mutableStateOf(inventory[device.address]?.favorite == true) }
            ElevatedCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(alias.ifBlank { device.hostname ?: device.reverseHostname ?: device.netbiosName ?: device.advertisedName ?: "Síťové zařízení" }, fontWeight = FontWeight.SemiBold)
                            Text(device.address, style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick = {
                            favorite = !favorite
                            NetworkInventory.update(context, device.address, InventoryMetadata(alias, favorite, notes))
                            inventoryRefresh++
                        }) { Text(if (favorite) "★" else "☆") }
                    }
                    val identity = DeviceClassifier.classify(device.hostname ?: device.reverseHostname ?: device.netbiosName ?: device.advertisedName, device.openPorts, device.serviceTypes)
                    Text(identity.category, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Výrobce: " + identity.vendor + " • " + identity.confidence + " jistota", style = MaterialTheme.typography.bodySmall)
                    Text("Identifikace: " + identity.model, style = MaterialTheme.typography.bodySmall)
                    Text(identity.evidence.joinToString(" "), style = MaterialTheme.typography.labelSmall)
                    Text(device.method + (device.latencyMs?.let { " • ${it} ms sondování" } ?: ""), style = MaterialTheme.typography.labelSmall)
                    device.connectLatencyMs?.let { Text("TCP connect odezva: " + it + " ms (nejrychlejší úspěšné spojení)", style = MaterialTheme.typography.labelSmall) }
                    device.reverseHostname?.let { Text("Reverse DNS: " + it, style = MaterialTheme.typography.bodySmall) }
                    device.netbiosName?.let { Text("NetBIOS: " + it, style = MaterialTheme.typography.bodySmall) }
                    if (device.serviceHints.isNotEmpty()) Text("Rozpoznané služby: " + device.serviceHints.joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                    if (device.discoverySources.isNotEmpty()) Text("Zdroje identifikace: " + device.discoverySources.joinToString(" • "), style = MaterialTheme.typography.labelSmall)
                    if (device.advertisedName != null) Text("Inzerovaný název služby: " + device.advertisedName, style = MaterialTheme.typography.labelSmall)
                    Text(
                        if (device.openPorts.isEmpty()) "Zjištěné TCP porty: žádné"
                        else "Otevřené TCP porty: " + device.openPorts.joinToString(),
                        style = MaterialTheme.typography.bodySmall
                    )
                    val auditFindings = NetworkSecurityAudit.analyze(device)
                    Text("SECURITY AUDIT • ${auditFindings.size} nálezů", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    auditFindings.forEach { finding ->
                        val findingColor = when (finding.severity) {
                            AuditSeverity.HIGH -> Color(0xFFFF7777)
                            AuditSeverity.WARNING -> Color(0xFFFFC477)
                            AuditSeverity.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        ElevatedCard {
                            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(finding.severity.name + " • " + finding.title, color = findingColor, fontWeight = FontWeight.Bold)
                                Text(finding.evidence, style = MaterialTheme.typography.labelSmall)
                                Text(finding.recommendation, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    OutlinedTextField(value = alias, onValueChange = { alias = it.take(80) }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Vlastní název zařízení") })
                    OutlinedTextField(value = notes, onValueChange = { notes = it.take(500) }, modifier = Modifier.fillMaxWidth(), minLines = 1, maxLines = 3, label = { Text("Poznámka k zařízení") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            NetworkInventory.update(context, device.address, InventoryMetadata(alias, favorite, notes))
                            inventoryRefresh++
                        }) { Text("Uložit inventář") }
                        OutlinedButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("IP adresa", device.address))
                        }) { Text("Kopírovat IP") }
                    }
                }
            }
        }
        item {
            Text(
                "Poznámka: InetAddress.isReachable() není zárukou čistého ICMP pingu. Zařízení blokující ICMP se přesto mohou objevit díky TCP connect sondám; zařízení bez odpovídajících služeb mohou zůstat skrytá. Porty samy o sobě nepotvrzují výrobce ani model. Android neposkytuje běžné aplikaci seznam klientů routeru ani spolehlivou MAC/IMEI identifikaci. Sken je omezen na aktivní IPv4 podsíť /24 až /30 a vynechává vlastní IP telefonu.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}


@Composable
private fun ScanActivityIndicator(title: String, detail: String) {
    val transition = rememberInfiniteTransition(label = "scan-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
        label = "scan-pulse-alpha"
    )
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF14251F)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                androidx.compose.foundation.Canvas(Modifier.size(9.dp).alpha(pulse)) {
                    drawCircle(Color(0xFF8CF0B5))
                }
                Text(title, color = Color(0xFF8CF0B5), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelLarge, letterSpacing = 1.2.sp)
                Spacer(Modifier.weight(1f))
                Text("ACTIVE", color = Color(0xFF8CF0B5), style = MaterialTheme.typography.labelSmall)
            }
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color(0xFF8CF0B5), trackColor = Color(0xFF263A32))
        }
    }
}

@Composable
private fun BluetoothScreen(context: Context, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var records by remember { mutableStateOf<List<BluetoothDeviceRecord>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("BLE sken vyhledává zařízení, která právě vysílají reklamní pakety.") }
    var callback by remember { mutableStateOf<ScanCallback?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.all { it }) startBluetoothScan(context, scope, { callback = it }, { records = it }, { message = it; scanning = false }, { scanning = it })
        else message = "Bluetooth oprávnění nebyla udělena."
    }

    DisposableEffect(Unit) {
        onDispose {
            BluetoothDiscovery.stop(context, callback)
        }
    }

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ElevatedCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Bluetooth Intelligence", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Pasivní vyhledávání Bluetooth Low Energy zařízení v dosahu. Bez párování a bez připojování.")
                    Button(
                        enabled = !scanning,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            records = emptyList()
                            if (!BluetoothDiscovery.hasPermissions(context)) {
                                val permissions = if (Build.VERSION.SDK_INT >= 31) {
                                    arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
                                } else {
                                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
                                }
                                permissionLauncher.launch(permissions)
                            } else {
                                startBluetoothScan(context, scope, { callback = it }, { records = it }, { message = it; scanning = false }, { scanning = it })
                            }
                        }
                    ) { Text(if (scanning) "Probíhá BLE sken…" else "⌁  Skenovat Bluetooth okolí") }
                    if (scanning) ScanActivityIndicator("BLUETOOTH DISCOVERY", "Naslouchám BLE reklamním paketům po omezenou dobu…")
                    Text(message, style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Zachycené identifikátory", style = MaterialTheme.typography.labelMedium)
                        Text(records.size.toString(), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        items(records, key = { it.address }) { device -> BluetoothDeviceCard(device, context) }
        item {
            Text("BLE sken nezachytí všechna Bluetooth zařízení. Klasické Bluetooth bez BLE vysílání, zařízení v úsporném režimu nebo zařízení, která právě neinzerují, se nemusí objevit. Některé telefony používají náhodné BLE adresy.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun BluetoothDeviceCard(device: BluetoothDeviceRecord, context: Context) {
    var open by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("ble_inventory", Context.MODE_PRIVATE) }
    var alias by remember(device.address) { mutableStateOf(prefs.getString(device.address, "") ?: "") }
    var notes by remember(device.address) { mutableStateOf(prefs.getString(device.address + "_notes", "") ?: "") }
    var favorite by remember(device.address) { mutableStateOf(prefs.getBoolean(device.address + "_favorite", false)) }
    var gattState by remember(device.address) { mutableStateOf("Nepřipojeno") }
    var characteristics by remember(device.address) { mutableStateOf<List<GattCharacteristicInfo>>(emptyList()) }
    var values by remember(device.address) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var gattError by remember(device.address) { mutableStateOf("") }
    val browser = remember(device.address) {
        BluetoothGattBrowser(
            context = context,
            onState = { gattState = it },
            onCharacteristics = { characteristics = it },
            onValue = { service, characteristic, value -> values = values + ("$service|$characteristic" to value) },
            onError = { gattError = it }
        )
    }
    DisposableEffect(browser) { onDispose { browser.close() } }

    ElevatedCard(onClick = { open = true }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(alias.ifBlank { device.name ?: "Zařízení bez vysílaného názvu" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(device.address)
            Text(device.deviceType + " • " + device.rssi + " dBm")
            TextButton(onClick = { open = true }) { Text("Detail, GATT a inventář") }
        }
    }
    if (open) AlertDialog(
        onDismissRequest = { browser.disconnect(); open = false },
        title = { Text(alias.ifBlank { device.name ?: "BLE zařízení" }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Adresa: " + device.address)
                Text("Typ: " + device.deviceType + " • RSSI " + device.rssi + " dBm")
                Text("Service UUID: " + device.serviceUuids.joinToString().ifBlank { "neohlášeny" })
                Text("Manufacturer IDs: " + device.manufacturerIds.joinToString().ifBlank { "neohlášeny" })
                OutlinedTextField(value = alias, onValueChange = { alias = it.take(80) }, label = { Text("Vlastní název") }, singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it.take(500) }, label = { Text("Poznámky") }, minLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = favorite, onCheckedChange = { favorite = it })
                    Text("Oblíbené zařízení")
                }
                HorizontalDivider()
                Text("BLE GATT průzkum", fontWeight = FontWeight.Bold)
                Text(gattState, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        gattError = ""
                        if (BluetoothDiscovery.hasPermissions(context)) browser.connect(device.address)
                        else gattError = "Nejdříve povol Bluetooth oprávnění při spuštění BLE skenu."
                    }) { Text("Připojit") }
                    OutlinedButton(onClick = { browser.disconnect() }) { Text("Odpojit") }
                }
                if (gattError.isNotBlank()) Text(gattError, color = MaterialTheme.colorScheme.error)
                if (characteristics.isEmpty()) Text("Po připojení se zde zobrazí služby a charakteristiky, které zařízení zpřístupní.")
                characteristics.forEach { item ->
                    ElevatedCard {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.uuid, fontWeight = FontWeight.SemiBold)
                            Text("Služba: " + item.serviceUuid, style = MaterialTheme.typography.labelSmall)
                            Text(item.properties, style = MaterialTheme.typography.labelSmall)
                            values[item.serviceUuid + "|" + item.uuid]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            if (item.readable) TextButton(onClick = { browser.read(item.serviceUuid, item.uuid) }) { Text("Číst hodnotu") }
                        }
                    }
                }
                Text("Prohlížeč provádí pouze explicitně vyžádané čtení. Nezapisuje hodnoty, nemění konfiguraci a nepáruje zařízení.", style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                prefs.edit().putString(device.address, alias)
                    .putString(device.address + "_notes", notes)
                    .putBoolean(device.address + "_favorite", favorite).apply()
                browser.disconnect()
                open = false
            }) { Text("Uložit do inventáře") }
        },
        dismissButton = { TextButton(onClick = { browser.disconnect(); open = false }) { Text("Zavřít") } }
    )
}

private fun startBluetoothScan(
    context: Context,
    scope: kotlinx.coroutines.CoroutineScope,
    onCallback: (ScanCallback?) -> Unit,
    onRecords: (List<BluetoothDeviceRecord>) -> Unit,
    onMessage: (String) -> Unit,
    onScanning: (Boolean) -> Unit
) {
    val found = java.util.concurrent.ConcurrentHashMap<String, BluetoothDeviceRecord>()
    onScanning(true)
    onMessage("Spouštím BLE skener…")
    val cb = BluetoothDiscovery.start(
        context,
        onDevice = { device ->
            found[device.address] = device
            scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
                onRecords(found.values.sortedByDescending { it.rssi })
                onMessage("Skenování probíhá. Zachyceno ${found.size} zařízení.")
            }
        },
        onError = { error ->
            scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
                onMessage(error)
                onScanning(false)
            }
        }
    )
    onCallback(cb)
    if (cb == null) {
        onScanning(false)
        return
    }
    scope.launch {
        delay(10000)
        BluetoothDiscovery.stop(context, cb)
        onCallback(null)
        val privacyMode = context.getSharedPreferences("privacy", Context.MODE_PRIVATE).getBoolean("stealth_mode", true)
        val saved = if (privacyMode) null else runCatching { MarkdownVault.saveBluetoothScan(context, found.values.toList()) }
        onScanning(false)
        onMessage(
            when {
                privacyMode -> "BLE sken dokončen. Privacy Mode je aktivní; report nebyl uložen."
                saved?.isSuccess == true -> "BLE sken dokončen. Zachyceno ${found.size} zařízení. Report uložen do Ethical World Vaultu."
                else -> "BLE sken dokončen, ale report se nepodařilo uložit: ${saved?.exceptionOrNull()?.message}"
            }
        )
    }
}

@Composable
private fun PrivacySettingsScreen(modifier: Modifier, enabled: Boolean, onEnabledChange: (Boolean) -> Unit) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ElevatedCard(colors = CardDefaults.elevatedCardColors(containerColor = Color(0xFF14251F))) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("PRIVACY / LOCAL FOOTPRINT CONTROL", color = Color(0xFF8CF0B5), fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text("Stealth Mode", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                Text("Omezuje automatické ukládání výsledků do lokálních reportů a historie. Nezakrývá síťovou komunikaci ani rádiové vysílání telefonu.")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(if (enabled) "PRIVACY MODE ZAPNUT" else "PRIVACY MODE VYPNUT", fontWeight = FontWeight.Bold); Text("Při zapnutí se nové automatické Wi-Fi, LAN a BLE reporty a změnová historie neukládají.", style = MaterialTheme.typography.bodySmall) }
                    Switch(checked = enabled, onCheckedChange = onEnabledChange)
                }
            }
        } }
        item { PrivacyFeature("Bez analytiky a reklam", "Aplikace aktuálně neobsahuje reklamní ani analytické SDK.") }
        item { PrivacyFeature("Lokální zpracování", "Výsledky skenování se zpracovávají v zařízení a neposílají se do vzdáleného analytického backendu.") }
        item { PrivacyFeature("Bez automatických reportů", "Při aktivním režimu se nové automatické Wi-Fi, LAN a BLE reporty a síťová změnová historie nevytvářejí. Již existující soubory ani ručně uložený inventář se automaticky nemažou.") }
        item { PrivacyFeature("Bez zálohy", "Android zálohování privátních dat aplikace je vypnuté v manifestu.") }
        item { PrivacyFeature("Co Stealth nedokáže", "Router a přístupový bod stále vidí síťový provoz telefonu. Operátor vidí mobilní připojení. BLE vysílání mohou zachytit okolní skenery. Android může evidovat oprávnění a systémové události. Režim nemění IP/MAC adresu, nevypíná rádiové vysílání a není anonymizační VPN.") }
        item { Text("Pro omezení identifikace na Wi-Fi použij systémovou funkci Androidu pro náhodnou MAC adresu konkrétní sítě. Aplikace nebude MAC podvrhovat ani obcházet systémové ochrany.", style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun PrivacyFeature(title: String, description: String) {
    ElevatedCard { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { Text(title, fontWeight = FontWeight.Bold); Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
}
