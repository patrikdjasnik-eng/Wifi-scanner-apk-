package cz.rabbithollow.aircrack

enum class AuditSeverity { INFO, WARNING, HIGH }

data class AuditFinding(
    val severity: AuditSeverity,
    val title: String,
    val evidence: String,
    val recommendation: String
)

/**
 * Heuristický audit pouze pozorovaných TCP portů. Neprovádí exploitaci ani
 * netvrdí, že samotný otevřený port dokazuje zranitelnost.
 */
object NetworkSecurityAudit {
    fun analyze(device: DiscoveredDevice): List<AuditFinding> {
        val ports = device.openPorts.toSet()
        return buildList {
            if (23 in ports) add(AuditFinding(
                AuditSeverity.HIGH, "Telnet je dostupný", "TCP/23 odpovídá.",
                "Pokud službu nepotřebuješ, vypni Telnet. Pro správu používej SSH a ověř zabezpečení účtů."
            ))
            if (21 in ports) add(AuditFinding(
                AuditSeverity.WARNING, "FTP je dostupný", "TCP/21 odpovídá.",
                "Ověř, zda je FTP nutné. Pro přenos citlivých dat preferuj SFTP nebo FTPS."
            ))
            if (5555 in ports) add(AuditFinding(
                AuditSeverity.HIGH, "Možný ADB TCP endpoint", "TCP/5555 odpovídá; port sám nepotvrzuje ADB.",
                "Na Androidu vypni bezdrátové ladění, pokud ho právě nepoužíváš. Zkontroluj spárovaná ladicí zařízení."
            ))
            if (5900 in ports) add(AuditFinding(
                AuditSeverity.WARNING, "VNC služba je dostupná", "TCP/5900 odpovídá.",
                "Ověř autentizaci, šifrování a omezení přístupu pouze na důvěryhodné adresy."
            ))
            if (3389 in ports) add(AuditFinding(
                AuditSeverity.WARNING, "RDP služba je dostupná", "TCP/3389 odpovídá.",
                "Omez RDP na VPN nebo důvěryhodné adresy a používej MFA, kde je dostupné."
            ))
            if (445 in ports) add(AuditFinding(
                AuditSeverity.INFO, "SMB je dostupné", "TCP/445 odpovídá.",
                "Ověř aktualizace SMB, vypni SMBv1 a omez sdílení i přístupová oprávnění."
            ))
            if (80 in ports || 8080 in ports || 8081 in ports) add(AuditFinding(
                AuditSeverity.INFO, "HTTP služba bez TLS může být dostupná",
                "Odpovídá TCP port ${listOf(80, 8080, 8081).filter { it in ports }.joinToString()}.",
                "Pokud jde o administrační rozhraní, preferuj HTTPS a nevystavuj jej do nedůvěryhodných sítí."
            ))
            if (ports.isEmpty()) add(AuditFinding(
                AuditSeverity.INFO, "Nebyl potvrzen žádný sledovaný otevřený TCP port",
                "Sken neprokázal otevřené porty z vybraného seznamu.",
                "Neznamená to, že zařízení nemá služby; firewall, UDP nebo nepokryté porty mohou zůstat skryté."
            ))
        }
    }
}
