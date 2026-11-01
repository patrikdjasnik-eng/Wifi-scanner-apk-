package cz.rabbithollow.aircrack

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lokální Markdown vault aplikace. Všechny reporty zůstávají v privátním úložišti aplikace.
 */
object MarkdownVault {
    data class SavedReport(val file: File, val relativePath: String)

    data class WifiReportEntry(
        val ssid: String,
        val bssid: String,
        val frequency: Int,
        val rssi: Int,
        val capabilities: String,
        val channelWidth: String,
        val ageSeconds: Long
    )


    fun saveBluetoothScan(context: Context, devices: List<BluetoothDeviceRecord>): SavedReport {
        val root = File(context.filesDir, "ethical-world-vault")
        val scans = File(root, "Skeny")
        check(scans.exists() || scans.mkdirs()) { "Nepodařilo se vytvořit adresář Markdown Vaultu." }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date())
        val readable = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale("cs", "CZ")).format(Date())
        val file = File(scans, "bluetooth-sken-$stamp.md")
        val body = buildString {
            appendLine("---")
            appendLine("typ: bluetooth-ble-sken")
            appendLine("datum: \"$readable\"")
            appendLine("pocet_zarizeni: ${devices.size}")
            appendLine("---")
            appendLine()
            appendLine("# Report Bluetooth Low Energy")
            appendLine()
            appendLine("- **Datum:** $readable")
            appendLine("- **Zachycená zařízení:** ${devices.size}")
            appendLine()
            if (devices.isEmpty()) appendLine("Nebyla zachycena žádná BLE reklama.")
            devices.forEachIndexed { index, device ->
                appendLine("## ${index + 1}. ${device.name ?: "Zařízení bez názvu"}")
                appendLine()
                appendLine("- **Adresa:** ${device.address}")
                appendLine("- **RSSI:** ${device.rssi} dBm")
                appendLine("- **Kategorie indikovaná UUID:** ${device.deviceType}")
                appendLine("- **Manufacturer ID:** ${device.manufacturerIds.joinToString().ifBlank { "neuvedeno" }}")
                appendLine("- **Service UUID:** ${device.serviceUuids.joinToString().ifBlank { "neuvedeno" }}")
                appendLine()
            }
            appendLine("## Omezení")
            appendLine()
            appendLine("Report zachycuje pouze BLE reklamní pakety dostupné Androidu. Nejde o kompletní seznam všech Bluetooth zařízení. Název, adresa a manufacturer ID jsou pouze indicie, nikoli ověřená identita. Aplikace zařízení nepáruje ani se k nim nepřipojuje.")
        }
        check(file.writeText(body, Charsets.UTF_8).let { file.exists() && file.length() > 0L }) {
            "Bluetooth report se nepodařilo uložit."
        }
        val index = File(root, "INDEX.md")
        val link = "- [Bluetooth BLE sken $readable](Skeny/${file.name}) — ${devices.size} zařízení"
        val previous = if (index.exists()) index.readText(Charsets.UTF_8) else "# Ethical World – síťový vault\n\nAutomaticky vytvářené reporty ze skenování.\n\n## Historie skenů\n"
        index.writeText(previous.trimEnd() + "\n" + link + "\n", Charsets.UTF_8)
        return SavedReport(file, "ethical-world-vault/Skeny/${file.name}")
    }

    fun saveWifiScan(context: Context, networks: List<WifiReportEntry>, confirmedFresh: Boolean): SavedReport {
        val root = File(context.filesDir, "ethical-world-vault")
        val scans = File(root, "Skeny")
        check(scans.exists() || scans.mkdirs()) { "Nepodařilo se vytvořit adresář Markdown Vaultu." }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date())
        val readable = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale("cs", "CZ")).format(Date())
        val file = File(scans, "wifi-okoli-$stamp.md")
        val body = buildString {
            appendLine("---")
            appendLine("typ: wifi-sken")
            appendLine("datum: \"$readable\"")
            appendLine("potvrzeny_novy_sken: $confirmedFresh")
            appendLine("pocet_siti: ${networks.size}")
            appendLine("---")
            appendLine()
            appendLine("# Report okolních Wi-Fi sítí")
            appendLine()
            appendLine("- **Datum:** $readable")
            appendLine("- **Nové výsledky potvrzené Androidem:** ${if (confirmedFresh) "ano" else "ne – může jít o mezipaměť"}")
            appendLine("- **Počet záznamů:** ${networks.size}")
            appendLine()
            networks.forEachIndexed { index, network ->
                appendLine("## ${index + 1}. ${network.ssid}")
                appendLine()
                appendLine("- **BSSID:** ${network.bssid}")
                appendLine("- **Frekvence:** ${network.frequency} MHz")
                appendLine("- **RSSI:** ${network.rssi} dBm")
                appendLine("- **Šířka kanálu:** ${network.channelWidth}")
                appendLine("- **Zabezpečení hlášené AP:** ${network.capabilities}")
                appendLine("- **Stáří výsledku:** ${network.ageSeconds} s")
                appendLine()
            }
            appendLine("## Bezpečnostní poznámky")
            appendLine()
            appendLine("Tento report pouze zaznamenává veřejně vysílané informace z Wi-Fi beacon/probe odpovědí předané Androidem. Neobsahuje hesla ani pokusy o obcházení zabezpečení. Připojení k síti musí proběhnout se souhlasem provozovatele a přes systémové rozhraní Androidu.")
        }
        check(file.writeText(body, Charsets.UTF_8).let { file.exists() && file.length() > 0L }) {
            "Wi-Fi Markdown report se nepodařilo uložit."
        }
        val index = File(root, "INDEX.md")
        val link = "- [Wi-Fi sken $readable](Skeny/${file.name}) — ${networks.size} sítí"
        val previous = if (index.exists()) index.readText(Charsets.UTF_8) else "# Ethical World – síťový vault\n\nAutomaticky vytvářené reporty ze skenování.\n\n## Historie skenů\n"
        index.writeText(previous.trimEnd() + "\n" + link + "\n", Charsets.UTF_8)
        return SavedReport(file, "ethical-world-vault/Skeny/${file.name}")
    }

    fun saveScan(context: Context, result: LanScanResult): SavedReport {
        val root = File(context.filesDir, "ethical-world-vault")
        val scans = File(root, "Skeny")
        check(scans.exists() || scans.mkdirs()) { "Nepodařilo se vytvořit adresář Markdown Vaultu." }

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(Date())
        val readable = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale("cs", "CZ")).format(Date())
        val file = File(scans, "sitovy-sken-$stamp.md")
        val body = buildString {
            appendLine("---")
            appendLine("typ: sitovy-sken")
            appendLine("datum: \"$readable\"")
            appendLine("podsít: \"${result.subnet}\"")
            appendLine("pocet_zarizeni: ${result.devices.size}")
            appendLine("kontrolovane_adresy: ${result.checkedHosts}")
            appendLine("---")
            appendLine()
            appendLine("# Report skenování lokální sítě")
            appendLine()
            appendLine("- **Datum:** $readable")
            appendLine("- **Rozsah:** ${result.subnet}")
            appendLine("- **Prověřené adresy:** ${result.checkedHosts}")
            appendLine("- **Nalezená zařízení:** ${result.devices.size}")
            appendLine("- **Vlastní IP telefonu (vyloučené):** ${result.ownAddresses.sorted().joinToString().ifBlank { "nezjištěna" }}")
            appendLine()
            appendLine("## Přehled zařízení")
            appendLine()
            if (result.devices.isEmpty()) appendLine("V tomto skenu nebylo nalezeno žádné odpovídající zařízení.")
            result.devices.forEachIndexed { index, device ->
                val identity = DeviceClassifier.classify(device.hostname ?: device.reverseHostname ?: device.netbiosName ?: device.advertisedName, device.openPorts, device.serviceTypes)
                appendLine("### ${index + 1}. ${identity.category}")
                appendLine()
                val inventory = NetworkInventory.get(context, device.address)
                appendLine("- **IP adresa:** ${device.address}")
                appendLine("- **Vlastní název:** ${inventory.alias.ifBlank { "nenastaven" }}")
                appendLine("- **Oblíbené:** ${if (inventory.favorite) "ano" else "ne"}")
                appendLine("- **Poznámka:** ${inventory.notes.ifBlank { "žádná" }}")
                appendLine("- **Hostname:** ${device.hostname ?: "nezjištěn"}")
                appendLine("- **Reverse DNS:** ${device.reverseHostname ?: "nezjištěno"}")
                appendLine("- **NetBIOS:** ${device.netbiosName ?: "nezjištěno"}")
                appendLine("- **Inzerovaný název služby:** ${device.advertisedName ?: "nezjištěn"}")
                appendLine("- **Odhad výrobce:** ${identity.vendor}")
                appendLine("- **Typ/model:** ${identity.model}")
                appendLine("- **Jistota klasifikace:** ${identity.confidence}")
                appendLine("- **Metoda detekce:** ${device.method}")
                appendLine("- **TCP aktivní odmítnutí:** ${if (device.tcpRejected) "ano" else "ne"}")
                appendLine("- **Doba sondování hosta:** ${device.latencyMs?.let { "$it ms" } ?: "nezjištěna"}")
                appendLine("- **Nejrychlejší úspěšné TCP connect:** ${device.connectLatencyMs?.let { "$it ms" } ?: "nezjištěno"}")
                appendLine("- **Otevřené TCP porty:** ${device.openPorts.joinToString().ifBlank { "nezjištěny" }}")
                appendLine("- **Rozpoznané služby / discovery:** ${device.serviceHints.joinToString().ifBlank { "žádné" }}")
                appendLine("- **Zdroje identifikace:** ${device.discoverySources.joinToString().ifBlank { "ping/TCP" }}")
                appendLine("- **Typy DNS-SD / UPnP:** ${device.serviceTypes.joinToString().ifBlank { "žádné" }}")
                appendLine("- **Indicie:** ${identity.evidence.joinToString(" ")}")
                appendLine()
            }
            appendLine("## Metodika a omezení")
            appendLine()
            appendLine("Klasifikace je heuristická a vychází z hostname, reverzního DNS, NetBIOS, otevřených TCP portů a oznámených DNS-SD/UPnP typů služeb. Reklamní název služby nemusí být hostname ani název modelu. Nejde o potvrzení výrobce ani modelu. Android nemusí umožnit ICMP Echo; systémový test dostupnosti proto není garantovaný ICMP ping. Neodpovídající zařízení mohou být aktivní, ale blokovat testy.")
            appendLine()
            appendLine("## Doporučení")
            appendLine()
            appendLine("- Ověřit neznámá zařízení v administraci routeru.")
            appendLine("- U rozpoznaných služeb provést pouze autorizovanou diagnostiku.")
            appendLine("- Porovnat další sken a zaznamenat nová nebo zmizelá zařízení.")
        }
        check(file.writeText(body, Charsets.UTF_8).let { file.exists() && file.length() > 0L }) {
            "Markdown report se nepodařilo uložit."
        }

        val index = File(root, "INDEX.md")
        val link = "- [Sken $readable](Skeny/${file.name}) — ${result.devices.size} zařízení, ${result.subnet}"
        val previous = if (index.exists()) index.readText(Charsets.UTF_8) else "# Ethical World – síťový vault\n\nAutomaticky vytvářené reporty ze skenování.\n\n## Historie skenů\n"
        val updated = if (previous.contains(file.name)) previous else previous.trimEnd() + "\n" + link + "\n"
        index.writeText(updated, Charsets.UTF_8)

        return SavedReport(file, "ethical-world-vault/Skeny/${file.name}")
    }
}
