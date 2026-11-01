package cz.rabbithollow.aircrack

data class DeviceIdentity(
    val category: String,
    val vendor: String,
    val model: String,
    val confidence: String,
    val evidence: List<String>
)

/**
 * Konzervativní klasifikace podle veřejně pozorovatelných síťových indicií.
 * Nikdy nevydává heuristický odhad za potvrzenou značku nebo model.
 */
object DeviceClassifier {
    fun classify(hostname: String?, ports: List<Int>): DeviceIdentity {
        val name = hostname.orEmpty().lowercase()
        val evidence = mutableListOf<String>()
        val result = when {
            listOf("iphone", "ipad", "android", "galaxy", "pixel", "phone").any { name.contains(it) } -> {
                evidence += "Název zařízení obsahuje označení mobilního zařízení."
                DeviceIdentity("Mobilní zařízení", "Neurčeno", "Neověřený hostname", "Střední", evidence)
            }
            listOf("apple", "airplay", "homepod", "appletv").any { name.contains(it) } -> {
                evidence += "Hostname obsahuje Apple/AirPlay indikátor."
                DeviceIdentity("Multimediální zařízení", "Možná Apple", "Neověřený hostname", "Střední", evidence)
            }
            listOf("niceboy", "speaker", "soundbar", "homepod", "sonos").any { name.contains(it) } -> {
                evidence += "Hostname připomíná audio zařízení."
                DeviceIdentity("Audio zařízení", "Neurčeno", "Neověřený hostname", "Nízká", evidence)
            }
            ports.any { it in listOf(554, 8554) } -> {
                evidence += "Otevřený RTSP port (554/8554)."
                DeviceIdentity("Kamera / multimediální zařízení", "Neurčeno", "RTSP služba", "Nízká", evidence)
            }
            ports.any { it in listOf(631, 9100, 515) } -> {
                evidence += "Otevřený tiskový port."
                DeviceIdentity("Tiskárna", "Neurčeno", "Síťová tisková služba", "Střední", evidence)
            }
            ports.any { it in listOf(1883, 8883) } -> {
                evidence += "Otevřený TCP port běžně používaný MQTT/IoT službami."
                DeviceIdentity("Chytrá domácnost / IoT", "Neurčeno", "IoT síťová služba", "Nízká", evidence)
            }
            ports.any { it in listOf(445, 139, 2049) } -> {
                evidence += "Otevřená služba sdílení souborů."
                DeviceIdentity("NAS / počítač / úložiště", "Neurčeno", "Síťové sdílení", "Střední", evidence)
            }
            ports.any { it in listOf(8008, 8009, 8060) } -> {
                evidence += "Otevřený port používaný některými streamovacími zařízeními."
                DeviceIdentity("Streamovací zařízení", "Neurčeno", "Multimediální služba", "Nízká", evidence)
            }
            ports.isNotEmpty() -> {
                evidence += "Detekovány otevřené TCP porty: ${ports.joinToString()}."
                DeviceIdentity("Síťové zařízení", "Neurčeno", "Typ nezjištěn", "Nízká", evidence)
            }
            else -> {
                evidence += "Zařízení odpovědělo na test dostupnosti, ale nebyly zjištěny rozpoznávací indicie."
                DeviceIdentity("Neznámé zařízení", "Neurčeno", "Neznámý typ", "Nedostatečná", evidence)
            }
        }
        return result.copy(evidence = evidence)
    }
}
