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

    fun saveScan(context: Context, result: LanScanResult): SavedReport {
        val root = File(context.filesDir, "ethical-world-vault")
        val scans = File(root, "Skeny")
        check(scans.exists() || scans.mkdirs()) { "Nepodařilo se vytvořit adresář Markdown Vaultu." }

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        val readable = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale("cs", "CZ")).format(Date())
        val file = File(scans, "sitovy-sken-$stamp.md")
        val body = buildString {
            appendLine("---")
            appendLine("typ: sitovy-sken")
            appendLine("datum: \"$readable\"")
            appendLine("podsит: \"${result.subnet}\"".replace("podsит", "podsít"))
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
                val identity = DeviceClassifier.classify(device.hostname, device.openPorts)
                appendLine("### ${index + 1}. ${identity.category}")
                appendLine()
                appendLine("- **IP adresa:** ${device.address}")
                appendLine("- **Hostname:** ${device.hostname ?: "nezjištěn"}")
                appendLine("- **Odhad výrobce:** ${identity.vendor}")
                appendLine("- **Typ/model:** ${identity.model}")
                appendLine("- **Jistota klasifikace:** ${identity.confidence}")
                appendLine("- **Metoda detekce:** ${device.method}")
                appendLine("- **Otevřené TCP porty:** ${device.openPorts.joinToString().ifBlank { "nezjištěny" }}")
                appendLine("- **Indicie:** ${identity.evidence.joinToString(" ")}")
                appendLine()
            }
            appendLine("## Metodika a omezení")
            appendLine()
            appendLine("Klasifikace je heuristická a vychází pouze z hostname a omezeného seznamu TCP portů. Nejde o potvrzení výrobce ani modelu. Android nemusí umožnit ICMP Echo; systémový test dostupnosti proto není garantovaný ICMP ping. Neodpovídající zařízení mohou být aktivní, ale blokovat testy.")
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
