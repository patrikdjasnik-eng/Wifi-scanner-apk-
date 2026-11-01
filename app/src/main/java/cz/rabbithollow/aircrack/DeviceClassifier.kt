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
    fun classify(hostname: String?, ports: List<Int>): DeviceIdentity {
        val name = hostname.orEmpty().lowercase()
        val p = ports.toSet()
        val evidence = mutableListOf<String>()
        val result = when {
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
