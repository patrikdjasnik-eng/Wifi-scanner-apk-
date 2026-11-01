package cz.rabbithollow.aircrack

data class DeviceIdentity(
    val category: String,
    val vendor: String,
    val model: String,
    val confidence: String,
    val evidence: List<String>
)

/**
 * Konzervativní klasifikace podle hostname a veřejně dostupných TCP služeb.
 * Port není jednoznačným identifikátorem zařízení; model se nikdy nedopočítává jako fakt.
 */
object DeviceClassifier {
    fun classify(
        hostname: String?,
        ports: List<Int>,
        serviceTypes: List<String> = emptyList()
    ): DeviceIdentity {
        val name = hostname.orEmpty().lowercase()
        val services = serviceTypes.joinToString(" ").lowercase()
        val p = ports.toSet()
        val evidence = mutableListOf<String>()
        val result = when {
            services.contains("_printer") || services.contains("_ipp") || services.contains("_pdl") -> {
                evidence += "mDNS/DNS-SD inzeruje tiskovou službu."
                DeviceIdentity("Tiskárna", "Neurčeno", "Inzerovaná síťová tisková služba", "Střední", evidence)
            }
            services.contains("_airplay") || services.contains("_androidtvremote2") -> {
                evidence += "mDNS/DNS-SD inzeruje AirPlay nebo Android TV službu."
                DeviceIdentity("Multimediální zařízení", "Neurčeno", "AirPlay / Android TV služba", "Střední", evidence)
            }
            services.contains("_raop") || services.contains("_spotify-connect") -> {
                evidence += "mDNS/DNS-SD inzeruje audio streaming službu."
                DeviceIdentity("Audio zařízení", "Neurčeno", "Audio streaming služba", "Střední", evidence)
            }
            services.contains("_googlecast") -> {
                evidence += "mDNS/DNS-SD inzeruje Google Cast; službu mohou vysílat i některé telefony."
                DeviceIdentity("Cast / multimediální zařízení", "Možný Google", "Google Cast služba", "Střední", evidence)
            }
            services.contains("_hap") || services.contains("_matter") -> {
                evidence += "mDNS/DNS-SD inzeruje HomeKit nebo Matter službu."
                DeviceIdentity("Chytrá domácnost / IoT", "Neurčeno", "HomeKit / Matter služba", "Střední", evidence)
            }
            services.contains("_smb") || services.contains("_afpovertcp") -> {
                evidence += "mDNS/DNS-SD inzeruje službu sdílení souborů."
                DeviceIdentity("NAS / počítač / úložiště", "Neurčeno", "Síťové sdílení", "Střední", evidence)
            }
            services.contains("_ssh") || services.contains("_sftp") -> {
                evidence += "mDNS/DNS-SD inzeruje vzdálenou shell/SFTP službu."
                DeviceIdentity("Počítač / server", "Neurčeno", "SSH / SFTP služba", "Střední", evidence)
            }
            services.contains("mediarenderer") -> {
                evidence += "SSDP/UPnP inzeruje MediaRenderer."
                DeviceIdentity("Multimediální zařízení", "Neurčeno", "UPnP MediaRenderer", "Střední", evidence)
            }
            services.contains("mediaserver") -> {
                evidence += "SSDP/UPnP inzeruje MediaServer."
                DeviceIdentity("NAS / multimediální server", "Neurčeno", "UPnP MediaServer", "Střední", evidence)
            }
            services.contains("internetgatewaydevice") || services.contains("wanconnectiondevice") -> {
                evidence += "SSDP/UPnP inzeruje síťovou bránu."
                DeviceIdentity("Router / síťová brána", "Neurčeno", "UPnP gateway", "Střední", evidence)
            }
            listOf("iphone", "ipad", "android", "galaxy", "pixel", "phone").any(name::contains) -> {
                evidence += "Hostname obsahuje označení mobilního zařízení."
                DeviceIdentity("Mobilní zařízení", "Neurčeno", "Model nelze z hostname potvrdit", "Střední", evidence)
            }
            5555 in p -> {
                evidence += "Otevřený TCP/5555 může souviset s Android Debug Bridge; služba nebyla aplikačně ověřena."
                DeviceIdentity("Možné Android zařízení", "Možný Android", "ADB port 5555 (neověřeno)", "Nízká", evidence)
            }
            62078 in p -> {
                evidence += "TCP/62078 bývá spojován se službami synchronizace Apple zařízení; samotný port není důkaz iPhonu."
                DeviceIdentity("Možné mobilní zařízení", "Možný Apple", "Apple device service (neověřeno)", "Nízká", evidence)
            }
            listOf("apple", "airplay", "homepod", "appletv").any(name::contains) || p.any { it in setOf(7000, 7001, 8008, 8009) } -> {
                evidence += "Hostname nebo otevřený port odpovídá některým Apple/AirPlay/Cast službám."
                DeviceIdentity("Multimediální zařízení", "Možný Apple / Cast", "Služba AirPlay/Cast (neověřeno)", "Nízká", evidence)
            }
            p.any { it in setOf(554, 8554) } -> {
                evidence += "Otevřený RTSP port (554/8554)."
                DeviceIdentity("Kamera / multimediální zařízení", "Neurčeno", "RTSP služba", "Nízká", evidence)
            }
            p.any { it in setOf(631, 9100, 515) } -> {
                evidence += "Otevřený tiskový port (IPP/RAW/LPD)."
                DeviceIdentity("Tiskárna", "Neurčeno", "Síťová tisková služba", "Střední", evidence)
            }
            p.any { it in setOf(1883, 8883) } -> {
                evidence += "Otevřený TCP port běžně používaný MQTT/IoT službami."
                DeviceIdentity("Chytrá domácnost / IoT", "Neurčeno", "MQTT služba (neověřeno)", "Nízká", evidence)
            }
            p.any { it in setOf(445, 139, 2049, 548) } -> {
                evidence += "Otevřená služba sdílení souborů."
                DeviceIdentity("NAS / počítač / úložiště", "Neurčeno", "Síťové sdílení", "Střední", evidence)
            }
            3389 in p || 5900 in p -> {
                evidence += "Otevřená vzdálená administrační služba (RDP/VNC)."
                DeviceIdentity("Počítač / server", "Neurčeno", "Vzdálená správa", "Střední", evidence)
            }
            p.isNotEmpty() -> {
                evidence += "Detekovány TCP porty: ${p.sorted().joinToString()}."
                DeviceIdentity("Síťové zařízení", "Neurčeno", "Typ nezjištěn", "Nízká", evidence)
            }
            else -> {
                evidence += "Zařízení odpovědělo na systémový test dostupnosti, ale neposkytlo rozpoznávací TCP služby."
                DeviceIdentity("Neznámé zařízení", "Neurčeno", "Typ nezjištěn", "Nedostatečná", evidence)
            }
        }
        return result.copy(evidence = evidence)
    }
}
